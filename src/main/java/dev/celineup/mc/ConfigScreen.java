package dev.celineup.mc;

import dev.celineup.CeLineup;
import dev.celineup.core.Calibration;
import dev.celineup.core.Store;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.function.Function;

/** Settings screen (Mod Menu, or /cel config). Only vanilla widgets, so it needs no drawing code of its own. */
public class ConfigScreen extends Screen {
    private static final List<String> SHOW = List.of("held", "all", "off");
    private static final List<Integer> RANGE = List.of(32, 48, 64, 96, 128, 192, 256);

    private final Screen parent;
    private EditBox author;
    private boolean confirmReset;

    public ConfigScreen(Screen parent) {
        super(Component.translatable("celineup.config.title"));
        this.parent = parent;
    }

    private static Store.Settings s() { return CeLineup.store.settings; }

    private static void save() { CeLineup.store.saveSettings(); }

    private static <T> CycleButton.Builder<T> cycle(Function<T, Component> name, T value) {
        //#if MC >= 1.21.11
        return CycleButton.builder(name, value);
        //#else
        return CycleButton.builder(name).withInitialValue(value);
        //#endif
    }

    @Override
    protected void init() {
        int w = 240, x = width / 2 - w / 2, y = Math.max(24, Math.min(height / 6, height - 10 * 24 - 8)), row = 24;
        addRenderableWidget(new StringWidget(0, y - 20, width, 9, title, font));

        String show = SHOW.contains(s().show) ? s().show : "held";
        addRenderableWidget(cycle((String v) -> Component.translatable("celineup.config.show." + v), show)
            .withValues(SHOW)
            .create(x, y, w, 20, Component.translatable("celineup.config.show"), (b, v) -> { s().show = v; save(); }));
        y += row;
        addRenderableWidget(CycleButton.onOffBuilder(s().predict)
            .create(x, y, w, 20, Component.translatable("celineup.config.predict"), (b, v) -> { s().predict = v; save(); }));
        y += row;
        addRenderableWidget(CycleButton.onOffBuilder(s().miniview)
            .create(x, y, w, 20, Component.translatable("celineup.config.miniview"), (b, v) -> { s().miniview = v; save(); }));
        y += row;
        addRenderableWidget(CycleButton.onOffBuilder(s().builtin)
            .create(x, y, w, 20, Component.translatable("celineup.config.builtin"), (b, v) -> { s().builtin = v; save(); }));
        y += row;
        int range = RANGE.stream().min((a, b) -> Double.compare(Math.abs(a - s().range), Math.abs(b - s().range))).orElse(96);
        addRenderableWidget(cycle((Integer v) -> Component.translatable("celineup.config.blocks", v), range)
            .withValues(RANGE)
            .create(x, y, w, 20, Component.translatable("celineup.config.range"), (b, v) -> { s().range = v; save(); }));
        y += row;

        Component authorLabel = Component.translatable("celineup.config.author");
        int lw = Math.min(110, font.width(authorLabel) + 8);
        addRenderableWidget(new StringWidget(x, y + 6, lw, 9, authorLabel, font));
        author = new EditBox(font, x + lw, y, w - lw, 20, authorLabel);
        author.setMaxLength(32);
        author.setValue(s().author == null ? "" : s().author);
        author.setHint(Component.translatable("celineup.config.author.hint"));
        author.setResponder(v -> s().author = v.strip());
        addRenderableWidget(author);
        y += row;

        addRenderableWidget(Button.builder(Component.translatable("celineup.config.manage"), b -> Mc.setScreen(new LineupScreen(this)))
            .bounds(x, y, w, 20).build());
        y += row;

        Button reset = Button.builder(resetLabel(), b -> {
            if (!confirmReset) { confirmReset = true; b.setMessage(Component.translatable("celineup.config.calib.confirm")); return; }
            CeLineup.store.calib = new Calibration();
            CeLineup.store.saveCalib();
            CeLineup.tracker.setCalib(CeLineup.store.calib);
            confirmReset = false;
            b.setMessage(resetLabel());
        }).bounds(x, y, w, 20).build();
        addRenderableWidget(reset);
        y += row;

        String map = CeLineup.maps.current();
        Component status = Component.translatable("celineup.config.status",
            map == null ? Component.translatable("celineup.config.status.nomap") : Component.literal(map),
            CeLineup.store.lineups.size());
        addRenderableWidget(new StringWidget(0, y + 6, width, 9, status, font));
        y += row + 4;

        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose()).bounds(x, y, w, 20).build());
    }

    private static Component resetLabel() {
        return Component.translatable("celineup.config.calib", CeLineup.store.calib.samples.size());
    }

    @Override
    public void removed() {
        save();
        super.removed();
    }

    @Override
    public void onClose() {
        save();
        Mc.setScreen(parent);
    }
}
