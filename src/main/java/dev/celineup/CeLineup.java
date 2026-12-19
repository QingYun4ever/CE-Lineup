package dev.celineup;

import dev.celineup.core.Store;
import dev.celineup.core.ThrowRecord;
import dev.celineup.mc.Commands;
import dev.celineup.mc.CamCtl;
import dev.celineup.mc.Debug;
import dev.celineup.mc.Gate;
import dev.celineup.mc.Guide;
import dev.celineup.mc.Hud;
import dev.celineup.mc.MapDetect;
import dev.celineup.mc.Mc;
import dev.celineup.mc.Platform;
import dev.celineup.mc.Solve;
import dev.celineup.mc.Tracker;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import com.mojang.blaze3d.platform.InputConstants;

public final class CeLineup implements ClientModInitializer {
    public static Store store;
    public static Tracker tracker;
    public static MapDetect maps;
    public static Guide guide;
    private static KeyMapping keySave, keyCycle, keyMode, keyPredict;
    private static long ticks;
    /** a screen asked for by a command: opened on the next tick, after the chat screen has closed */
    private static java.util.function.Supplier<net.minecraft.client.gui.screens.Screen> openNext;

    public static void openLater(java.util.function.Supplier<net.minecraft.client.gui.screens.Screen> s) { openNext = s; }

    @Override
    public void onInitializeClient() {
        store = new Store(FabricLoader.getInstance().getConfigDir().resolve("celineup"));
        store.load();
        tracker = new Tracker(store.calib, CeLineup::ownThrow);
        maps = new MapDetect(store);
        guide = new Guide(store, maps, tracker);

        keySave = Platform.key("save", InputConstants.KEY_K);
        keyCycle = Platform.key("cycle", InputConstants.KEY_J);
        keyMode = Platform.key("mode", InputConstants.KEY_N);
        keyPredict = Platform.key("predict", InputConstants.KEY_M);
        CamCtl.init();

        ClientTickEvents.START_CLIENT_TICK.register(Solve::preTick);
        ClientTickEvents.END_CLIENT_TICK.register(CeLineup::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((h, mc) -> { tracker.clear(); Gate.onDisconnect(); Debug.close(); CamCtl.off(); Solve.clear(); });
        ClientSendMessageEvents.COMMAND.register(Gate::onCommand);
        ClientReceiveMessageEvents.GAME.register((msg, overlay) -> { if (!overlay) Gate.onMessage(msg.getString()); });
        ClientCommandRegistrationCallback.EVENT.register((d, ctx) -> Commands.register(d));
        Platform.world(partial -> guide.build(Minecraft.getInstance(), partial), () -> guide.draw);
        Platform.hud(g -> Hud.draw(g, guide));
    }

    private static void tick(Minecraft mc) {
        ticks++;
        if (openNext != null) { var s = openNext; openNext = null; Mc.setScreen(s.get()); }
        Gate.tick(mc);
        Debug.tick(mc);
        CamCtl.tick(mc, Gate.allowed(mc));
        Solve.tick(Gate.allowed(mc));
        if (ticks % 20 == 0) Debug.flush();
        if (!Gate.allowed(mc)) {
            // not in a practice room: no recording, no keys (the clicks are dropped, not kept for later)
            tracker.clear();
            while (keySave.consumeClick()) { }
            while (keyCycle.consumeClick()) { }
            while (keyMode.consumeClick()) { }
            while (keyPredict.consumeClick()) { }
            return;
        }
        tracker.tick(mc);
        maps.tick(mc.level, ticks);
        while (keySave.consumeClick()) Commands.quickSave();
        while (keyCycle.consumeClick()) guide.nextAtSpot();
        while (keyMode.consumeClick()) {
            String next = switch (store.settings.show) { case "held" -> "all"; case "all" -> "off"; default -> "held"; };
            store.settings.show = next;
            store.saveSettings();
            Mc.msg("点位显示：" + Commands.modeName(next));
        }
        while (keyPredict.consumeClick()) {
            store.settings.predict = !store.settings.predict;
            store.saveSettings();
            Mc.msg("轨迹预判：" + (store.settings.predict ? "开" : "关"));
        }
    }

    private static void ownThrow(ThrowRecord t, boolean calibrated) {
        if (calibrated) store.saveCalib();
        String map = maps.current();
        double dist = t.end.dist(t.snap.eye());
        Mc.msg(String.format("§7记录到%s（%s，飞了 %.1f 格）。按 §fK§7 保存%s", t.type.zh,
            Commands.fromThrow(t, map == null ? "?" : map).tech.describe(), dist, map == null ? "；先 /cel map set <地图> 告诉我这是哪张图" : ""));
    }

    // --- called from the packet listener mixin, on the client thread ---
    public static void onAdd(int id) {
        var level = Minecraft.getInstance().level;
        if (level == null || tracker == null || !Gate.allowed()) return;
        Entity e = level.getEntity(id);
        if (e != null) tracker.onAdd(e);
    }

    public static void onMove(int id, String kind) {
        var level = Minecraft.getInstance().level;
        if (level == null || tracker == null || !Gate.allowed()) return;
        tracker.onMove(level.getEntity(id), kind);
    }

    public static void onRemove(int id) {
        if (tracker != null) tracker.onRemove(id);
    }
}
