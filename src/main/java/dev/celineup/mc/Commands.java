package dev.celineup.mc;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import dev.celineup.CeLineup;
import dev.celineup.core.Calibration;
import dev.celineup.core.Lineup;
import dev.celineup.core.MapPrint;
import dev.celineup.core.NadeType;
import dev.celineup.core.PlayerSnap;
import dev.celineup.core.Store;
import dev.celineup.core.Technique;
import dev.celineup.core.ThrowRecord;
import dev.celineup.core.V3;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** /cel (= /celineup) client commands. */
public final class Commands {
    private Commands() { }

    private static LiteralArgumentBuilder<FabricClientCommandSource> lit(String n) { return LiteralArgumentBuilder.literal(n); }

    private static <T> RequiredArgumentBuilder<FabricClientCommandSource, T> arg(String n, com.mojang.brigadier.arguments.ArgumentType<T> t) {
        return RequiredArgumentBuilder.argument(n, t);
    }

    private static final SuggestionProvider<FabricClientCommandSource> IDS = (c, b) -> {
        String map = CeLineup.maps.current();
        for (Lineup l : CeLineup.store.lineups) if (map == null || map.equals(l.map)) b.suggest(l.id, Component.literal(l.type.zh + " " + l.name));
        return b.buildFuture();
    };

    private static final SuggestionProvider<FabricClientCommandSource> MAPS = (c, b) -> {
        List<String> names = new ArrayList<>(List.of("dust2", "mirage", "inferno", "infernonew", "nuke", "anubis", "cache", "vertigo", "dust3", "tuscan", "swyly", "ygyj"));
        for (MapPrint m : CeLineup.store.allMaps()) if (!names.contains(m.name)) names.add(m.name);
        for (String n : names) if (n.startsWith(b.getRemaining().toLowerCase())) b.suggest(n);
        return b.buildFuture();
    };

    public static void register(CommandDispatcher<FabricClientCommandSource> d) {
        for (String root : new String[]{"cel", "celineup"}) {
            d.register(lit(root)
                .executes(c -> help(c))
                .then(lit("help").executes(Commands::help))
                .then(lit("save").executes(c -> practice() ? save(c, null) : 0)
                    .then(arg("name", StringArgumentType.greedyString()).executes(c -> practice() ? save(c, StringArgumentType.getString(c, "name")) : 0)))
                .then(lit("list").executes(c -> practice() ? list(c) : 0))
                .then(lit("del").executes(c -> del(c, null))
                    .then(arg("id", StringArgumentType.word()).suggests(IDS).executes(c -> del(c, StringArgumentType.getString(c, "id")))))
                .then(lit("rename").then(arg("id", StringArgumentType.word()).suggests(IDS)
                    .then(arg("name", StringArgumentType.greedyString()).executes(c -> edit(c, "name")))))
                .then(lit("note").then(arg("id", StringArgumentType.word()).suggests(IDS)
                    .then(arg("text", StringArgumentType.greedyString()).executes(c -> edit(c, "note")))))
                .then(lit("side").then(arg("id", StringArgumentType.word()).suggests(IDS)
                    .then(arg("side", StringArgumentType.word()).suggests((c, b) -> { b.suggest("T"); b.suggest("CT"); b.suggest("-"); return b.buildFuture(); })
                        .executes(c -> edit(c, "side")))))
                .then(lit("map").executes(c -> practice() ? mapInfo(c) : 0)
                    .then(lit("set").then(arg("name", StringArgumentType.word()).suggests(MAPS).executes(c -> practice() ? mapSet(c) : 0)))
                    .then(lit("auto").executes(c -> { CeLineup.maps.clearManual(); Mc.msg("地图改回自动识别"); return 1; })))
                .then(lit("show")
                    .then(lit("off").executes(c -> show("off")))
                    .then(lit("held").executes(c -> show("held")))
                    .then(lit("all").executes(c -> show("all"))))
                .then(lit("predict")
                    .then(lit("on").executes(c -> predict(true)))
                    .then(lit("off").executes(c -> predict(false))))
                .then(lit("builtin")
                    .then(lit("on").executes(c -> builtin(true)))
                    .then(lit("off").executes(c -> builtin(false))))
                .then(lit("export").executes(c -> export(false)).then(lit("all").executes(c -> export(true))))
                .then(lit("import").executes(Commands::importClip))
                .then(lit("debug").executes(c -> debugStatus())
                    .then(lit("on").executes(c -> { Debug.set(true); Mc.msg("调试记录：开。在练习房里扔道具，每次都会在聊天栏显示预判和实际的偏差；完了用 /cel debug pack 打包"); return 1; }))
                    .then(lit("off").executes(c -> { Debug.set(false); Mc.msg("调试记录：关"); return 1; }))
                    .then(lit("pack").executes(c -> debugPack()))
                    .then(lit("mark").then(arg("text", StringArgumentType.greedyString()).executes(c -> {
                        Debug.mark(StringArgumentType.getString(c, "text")); Mc.msg("§7已在调试记录里加了标记"); return 1; }))))
                .then(lit("solve").executes(c -> practice() ? solve(1.0, 4) : 0)
                    .then(lit("stop").executes(c -> { Solve.stop(); Mc.msg("§7已取消"); return 1; }))
                    .then(lit("clear").executes(c -> { Solve.clear(); Mc.msg("§7反推结果已清除"); return 1; }))
                    .then(lit("save").then(arg("n", IntegerArgumentType.integer(1, 20)).executes(c -> solveSave(IntegerArgumentType.getInteger(c, "n")))))
                    .then(arg("tolerance", DoubleArgumentType.doubleArg(0.3, 6)).executes(c -> practice() ? solve(DoubleArgumentType.getDouble(c, "tolerance"), 4) : 0)
                        .then(arg("radius", IntegerArgumentType.integer(1, 48)).executes(c -> practice()
                            ? solve(DoubleArgumentType.getDouble(c, "tolerance"), IntegerArgumentType.getInteger(c, "radius")) : 0))))
                .then(lit("config").executes(c -> { CeLineup.openLater(() -> new ConfigScreen(null)); return 1; }))
                .then(lit("manage").executes(c -> { CeLineup.openLater(() -> new LineupScreen(null)); return 1; }))
                .then(lit("calib").executes(Commands::calib).then(lit("reset").executes(c -> {
                    CeLineup.store.calib = new Calibration(); CeLineup.store.saveCalib(); CeLineup.tracker.setCalib(CeLineup.store.calib);
                    Mc.msg("投掷校准已清空，回到默认参数"); return 1; })))
            );
        }
    }

    private static int solve(double tol, int radius) {
        Solve.start(tol, radius);
        return 1;
    }

    private static int solveSave(int n) {
        Lineup l = Solve.get(n);
        if (l == null) { Mc.msg("§e没有第 " + n + " 个反推结果"); return 0; }
        if (l.map == null) { Mc.msg("§e未识别地图，先 /cel map set <地图名>"); return 0; }
        Lineup c = new com.google.gson.Gson().fromJson(new com.google.gson.Gson().toJson(l), Lineup.class);
        c.id = Long.toString(System.currentTimeMillis(), 36);
        c.name = l.type.zh + " " + l.name.replace("反推#" + n, "反推");
        c.author = CeLineup.store.settings.author;
        c.source = "solve";
        CeLineup.store.lineups.add(c);
        CeLineup.store.saveLineups();
        Mc.msg("已保存为点位「" + c.name + "」（id " + c.id + "，可用 /cel rename 改名）");
        return 1;
    }

    private static int debugStatus() {
        Mc.msg("调试记录：" + (Debug.on() ? "开" : "关") + (Debug.file() != null ? "，当前文件 debug/" + Debug.file().getFileName() + "（" + Debug.lines() + " 行）" : ""));
        Mc.msg("§7/cel debug on|off · pack（打包发给开发者）· mark <说明>（在记录里插一条备注，比如“这颗明显偏近”）");
        return 1;
    }

    private static int debugPack() {
        try {
            var zip = Debug.pack();
            Mc.msg("已打包：config/celineup/export/" + zip.getFileName() + "，把这个文件发过来就行");
            try { Mc.openFolder(zip.getParent()); } catch (Exception ignored) { }
            return 1;
        } catch (Exception e) {
            Mc.msg("§c打包失败：" + e.getMessage());
            return 0;
        }
    }

    /** In-world commands work only in practice rooms (see Gate). */
    private static boolean practice() {
        if (Gate.allowed()) return true;
        Mc.msg("§c只在练习房里可用：在大厅输入 /ce practice <地图> 进入练习房");
        return false;
    }

    private static int help(CommandContext<FabricClientCommandSource> c) {
        Mc.msg("§f只在练习房生效（用 §e/ce practice <地图>§f 进入），实战里不会显示任何东西。");
        Mc.msg("§f扔一颗道具后按 §eK§f（或 /cel save <名字>）保存为点位。");
        Mc.msg("§7/cel list · del [id] · rename <id> <名字> · note <id> <说明> · side <id> T|CT");
        Mc.msg("§7/cel map [set <地图>|auto] · show off|held|all · predict on|off · builtin on|off");
        Mc.msg("§7/cel export [all]（复制到剪贴板）· import（从剪贴板导入）· calib [reset]");
        Mc.msg("§7/cel solve [容差] [范围]  中键定落点，再中键定出手位置，反推站哪、瞄哪（stop 取消 · clear 清除 · save <编号> 保存）");
        Mc.msg("§7/cel debug on|off|pack|mark  调试记录（预判不准时用）");
        Mc.msg("§7/cel manage  点位管理（改名、隐藏、删除、分享）· /cel config  设置");
        Mc.msg("§7按键：K 保存 · J 同一站位切换 · N 显示模式 · M 轨迹预判");
        return 1;
    }

    static int save(CommandContext<FabricClientCommandSource> c, String name) {
        ThrowRecord t = CeLineup.tracker.lastOwn();
        if (t == null) { Mc.msg("§c还没有记录到你的投掷：先扔一颗道具"); return 0; }
        String map = CeLineup.maps.current();
        if (map == null) { Mc.msg("§c不知道这是哪张地图：先 /cel map set <地图名>"); return 0; }
        Lineup l = fromThrow(t, map);
        if (name == null || name.isBlank()) {
            long n = CeLineup.store.lineups.stream().filter(x -> map.equals(x.map) && x.type == t.type).count() + 1;
            name = t.type.shortZh + n;
        }
        l.name = name.trim();
        CeLineup.store.lineups.add(l);
        CeLineup.store.saveLineups();
        Mc.msg("§a已保存 §f" + map + " · " + l.type.zh + " · " + l.name + " §7(" + l.tech.describe() + "，id " + l.id + ")");
        return 1;
    }

    public static Lineup fromThrow(ThrowRecord t, String map) {
        PlayerSnap s = t.snap;
        Lineup l = new Lineup();
        l.id = Store.newId();
        l.map = map;
        l.type = t.type;
        PlayerSnap standSnap = s.onGround() || t.lastGround == null ? s : t.lastGround;
        l.stand = round(standSnap.pos()).arr();
        l.eye = round(s.eye()).arr();
        l.yaw = s.yaw();
        l.pitch = s.pitch();
        Technique tech = new Technique();
        tech.jump = !s.onGround();
        tech.crouch = s.crouch();
        double hs = s.vel().hlen();
        tech.speed = Math.round(hs * 1000) / 1000.0;
        tech.move = hs < 0.03 ? "stand" : s.sprint() ? "run" : "walk";
        if (hs >= 0.03) tech.moveDir = round(new V3(s.vel().x(), 0, s.vel().z()).norm()).arr();
        tech.button = t.button;
        l.tech = tech;
        V3 v1 = t.v1();
        l.v1 = v1 == null ? null : round(v1).arr();
        l.path = new ArrayList<>();
        for (V3 p : t.path) l.path.add(round(p).arr());
        l.end = round(t.end).arr();
        var mc = Minecraft.getInstance();
        V3 st = l.standV();
        l.standBlock = Mc.blockId(mc.level, (int) Math.floor(st.x()), (int) Math.floor(st.y() - 0.01), (int) Math.floor(st.z()));
        l.author = mc.player == null ? "" : mc.player.getName().getString();
        l.created = System.currentTimeMillis();
        return l;
    }

    static V3 round(V3 v) { return new V3(r(v.x()), r(v.y()), r(v.z())); }
    static double r(double d) { return Math.round(d * 1000) / 1000.0; }

    private static int list(CommandContext<FabricClientCommandSource> c) {
        String map = CeLineup.maps.current();
        if (map == null) { Mc.msg("§c地图未识别"); return 0; }
        var p = Minecraft.getInstance().player;
        List<Lineup> l = new ArrayList<>(CeLineup.store.lineups.stream().filter(x -> map.equals(x.map)).toList());
        if (p != null) l.sort((a, b) -> Double.compare(a.standV().dist(Mc.v(p.position())), b.standV().dist(Mc.v(p.position()))));
        Mc.msg("§f" + map + "：你的点位 " + l.size() + " 个" + (CeLineup.store.settings.builtin ? "，内置 " + CeLineup.store.builtin.stream().filter(x -> map.equals(x.map)).count() + " 个" : ""));
        for (Lineup x : l.subList(0, Math.min(20, l.size())))
            Mc.msg(String.format("§7%s §f%s %s §7%s %s", x.id, x.type.zh, x.name, x.tech.describe(), p == null ? "" : String.format("%.0f格", x.standV().dist(Mc.v(p.position())))));
        return 1;
    }

    private static int del(CommandContext<FabricClientCommandSource> c, String id) {
        Lineup l = id == null ? CeLineup.guide.atSpot : CeLineup.store.find(id);
        if (l == null) { Mc.msg(id == null ? "§c站到一个点位上再删，或者 /cel del <id>" : "§c没有这个 id"); return 0; }
        if (!CeLineup.store.lineups.remove(l)) { Mc.msg("§c内置点位不能删，可以 /cel builtin off 隐藏"); return 0; }
        CeLineup.store.saveLineups();
        Mc.msg("已删除 " + l.type.zh + " " + l.name);
        return 1;
    }

    private static int edit(CommandContext<FabricClientCommandSource> c, String what) {
        Lineup l = CeLineup.store.find(StringArgumentType.getString(c, "id"));
        if (l == null || !CeLineup.store.lineups.contains(l)) { Mc.msg("§c没有这个 id（内置点位不能改）"); return 0; }
        switch (what) {
            case "name" -> l.name = StringArgumentType.getString(c, "name");
            case "note" -> l.note = StringArgumentType.getString(c, "text");
            case "side" -> { String s = StringArgumentType.getString(c, "side").toUpperCase(); l.side = s.equals("T") || s.equals("CT") ? s : ""; }
            default -> { }
        }
        CeLineup.store.saveLineups();
        Mc.msg("已更新 " + l.type.zh + " " + l.name);
        return 1;
    }

    private static int mapInfo(CommandContext<FabricClientCommandSource> c) {
        String m = CeLineup.maps.current();
        Mc.msg("当前地图：" + (m == null ? "§c未识别" : "§a" + m + (CeLineup.maps.isManual() ? "§7（手动）" : "§7（自动）")));
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, Double> e : CeLineup.maps.lastScores.entrySet())
            b.append(e.getKey()).append(' ').append(e.getValue() < 0 ? "-" : String.format("%.0f%%", e.getValue() * 100)).append("  ");
        if (b.length() > 0) Mc.msg("§7匹配度：" + b);
        return 1;
    }

    private static int mapSet(CommandContext<FabricClientCommandSource> c) {
        String name = StringArgumentType.getString(c, "name").toLowerCase();
        var mc = Minecraft.getInstance();
        if (mc.player == null) return 0;
        int n = CeLineup.maps.setManual(mc.level, name, Mc.v(mc.player.position()));
        Mc.msg("这张图记为 §a" + name + "§r，采了 " + n + " 个方块做指纹，下次进来会自动认出");
        return 1;
    }

    private static int show(String mode) {
        CeLineup.store.settings.show = mode;
        CeLineup.store.saveSettings();
        Mc.msg("点位显示：" + modeName(mode));
        return 1;
    }

    public static String modeName(String m) {
        return switch (m) { case "off" -> "关闭"; case "all" -> "一直显示全部"; default -> "手持道具时显示"; };
    }

    private static int predict(boolean on) {
        CeLineup.store.settings.predict = on;
        CeLineup.store.saveSettings();
        Mc.msg("轨迹预判：" + (on ? "开" : "关"));
        return 1;
    }

    private static int builtin(boolean on) {
        CeLineup.store.settings.builtin = on;
        CeLineup.store.saveSettings();
        Mc.msg("内置点位：" + (on ? "显示" : "隐藏"));
        return 1;
    }

    private static int export(boolean all) {
        String map = CeLineup.maps.current();
        if (!all && map == null) { Mc.msg("§c地图未识别，用 /cel export all 导出全部"); return 0; }
        List<Lineup> l = CeLineup.store.lineups.stream().filter(x -> all || map.equals(x.map)).toList();
        Minecraft.getInstance().keyboardHandler.setClipboard(Store.export(l));
        try {
            var f = CeLineup.store.exportFile(all ? "all" : map, l);
            Mc.msg("已导出 " + l.size() + " 个点位到剪贴板，并存到 config/celineup/export/" + f.getFileName());
        } catch (Exception e) {
            Mc.msg("已导出 " + l.size() + " 个点位到剪贴板");
        }
        return 1;
    }

    private static int importClip(CommandContext<FabricClientCommandSource> c) {
        try {
            int[] r = CeLineup.store.merge(Store.parseImport(Minecraft.getInstance().keyboardHandler.getClipboard()));
            Mc.msg("从剪贴板导入 " + r[0] + " 个点位" + (r[1] > 0 ? "，" + r[1] + " 个已经有了" : ""));
            return 1;
        } catch (Exception e) {
            Mc.msg("§c剪贴板里不是点位数据（先让对方 /cel export）");
            return 0;
        }
    }

    private static int calib(CommandContext<FabricClientCommandSource> c) {
        Calibration cal = CeLineup.store.calib;
        Mc.msg("投掷校准：" + cal.samples.size() + " 次你自己的投掷");
        for (Calibration.Model m : cal.models())
            Mc.msg(String.format("§7%s 力度 ×%.3f 上抬 %+.3f 跑动继承 %.2f/%.2f（%d 次）", m.button.isEmpty() ? "全部" : Guide.button(m.button), m.a, m.b, m.kh, m.ky, m.n));
        return 1;
    }

    /** For the K key: save with an auto name and offer the chat to rename. */
    public static void quickSave() {
        ThrowRecord t = CeLineup.tracker.lastOwn();
        if (t == null) { Mc.msg("§c还没有记录到你的投掷：先扔一颗道具"); return; }
        Mc.openChat("/cel save ");
    }

    static String typeName(NadeType t) { return t.zh; }
}
