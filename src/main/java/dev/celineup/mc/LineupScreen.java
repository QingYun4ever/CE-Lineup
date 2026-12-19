package dev.celineup.mc;

import dev.celineup.CeLineup;
import dev.celineup.core.Lineup;
import dev.celineup.core.NadeType;
import dev.celineup.core.Store;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Lineup manager: browse by map and grenade type, rename, hide, delete, and share (clipboard or files).
 * Built from vanilla buttons only and paged instead of scrolled, so it needs no drawing code per version.
 */
public class LineupScreen extends Screen {
    private static final String ALL = "";

    private final Screen parent;
    private String map;
    private NadeType type;              // null = all types
    private int page;
    private final Set<String> selected = new HashSet<>();
    private String renaming;            // id being renamed
    private String renameText = "";
    private String deleteArmed;         // id whose delete button was pressed once
    private Component status = Component.empty();

    public LineupScreen(Screen parent) {
        super(Component.translatable("celineup.manage.title"));
        this.parent = parent;
        String cur = CeLineup.maps.current();
        this.map = cur != null && store().lineupMaps().contains(cur) ? cur : ALL;
    }

    private static Store store() { return CeLineup.store; }

    private static Component t(String key, Object... args) { return Component.translatable("celineup.manage." + key, args); }

    private List<Lineup> shown() {
        List<Lineup> out = new ArrayList<>();
        for (Lineup l : store().forManage(map.isEmpty() ? null : map)) if (type == null || l.type == type) out.add(l);
        out.sort((a, b) -> {
            int c = String.valueOf(a.map).compareTo(String.valueOf(b.map));
            if (c != 0) return c;
            c = a.type.compareTo(b.type);
            return c != 0 ? c : String.valueOf(a.name).compareTo(String.valueOf(b.name));
        });
        return out;
    }

    private static <T> CycleButton.Builder<T> cycle(java.util.function.Function<T, Component> name, T value) {
        //#if MC >= 1.21.11
        return CycleButton.builder(name, value);
        //#else
        return CycleButton.builder(name).withInitialValue(value);
        //#endif
    }

    @Override
    protected void init() {
        int w = Math.min(width - 16, 420), x = (width - w) / 2, y = 6;
        addRenderableWidget(new StringWidget(0, y, width, 9, title, font));
        y += 14;

        // filters
        List<String> maps = new ArrayList<>();
        maps.add(ALL);
        maps.addAll(store().lineupMaps());
        if (!maps.contains(map)) map = ALL;
        int half = (w - 4) / 2;
        addRenderableWidget(cycle((String m) -> m.isEmpty() ? t("allmaps") : Component.literal(m), map).withValues(maps)
            .create(x, y, half, 20, t("map"), (b, v) -> { map = v; page = 0; cancelEdits(); rebuildWidgets(); }));
        List<String> types = new ArrayList<>();
        types.add(ALL);
        for (NadeType n : NadeType.values()) types.add(n.name());
        addRenderableWidget(cycle((String n) -> n.isEmpty() ? t("alltypes") : typeName(NadeType.valueOf(n)), type == null ? ALL : type.name())
            .withValues(types)
            .create(x + half + 4, y, w - half - 4, 20, t("type"), (b, v) -> { type = v.isEmpty() ? null : NadeType.valueOf(v); page = 0; cancelEdits(); rebuildWidgets(); }));
        y += 26;

        // rows
        List<Lineup> list = shown();
        int bottom = height - 90, rowH = 22;
        int perPage = Math.max(1, (bottom - y) / rowH);
        int pages = Math.max(1, (list.size() + perPage - 1) / perPage);
        page = Math.min(page, pages - 1);
        if (list.isEmpty()) addRenderableWidget(new StringWidget(0, y + 6, width, 9, t("empty"), font));
        for (int i = page * perPage; i < Math.min(list.size(), (page + 1) * perPage); i++, y += rowH) row(list.get(i), x, y, w);

        // paging
        addRenderableWidget(new StringWidget(0, bottom + 2, width, 9, status, font));
        int py = bottom + 14;
        Button prev = addRenderableWidget(Button.builder(Component.literal("<"), b -> { page--; cancelEdits(); rebuildWidgets(); }).bounds(x, py, 20, 20).build());
        prev.active = page > 0;
        Button next = addRenderableWidget(Button.builder(Component.literal(">"), b -> { page++; cancelEdits(); rebuildWidgets(); }).bounds(x + w - 20, py, 20, 20).build());
        next.active = page < pages - 1;
        addRenderableWidget(new StringWidget(x + 22, py + 6, w - 44, 9, t("page", page + 1, pages, list.size(), selected.size()), font));

        // sharing
        int by = py + 24, bw = (w - 8) / 3;
        Button expSel = addRenderableWidget(Button.builder(t("export.selected", selected.size()), b -> exportSelected())
            .bounds(x, by, bw, 20).tooltip(Tooltip.create(t("export.tip"))).build());
        expSel.active = !selected.isEmpty();
        addRenderableWidget(Button.builder(t("export.list"), b -> share(list, map.isEmpty() ? "all" : map))
            .bounds(x + bw + 4, by, bw, 20).tooltip(Tooltip.create(t("export.tip"))).build()).active = !list.isEmpty();
        addRenderableWidget(Button.builder(t("import.clip"), b -> importClip())
            .bounds(x + 2 * (bw + 4), by, w - 2 * (bw + 4), 20).build());
        by += 24;
        addRenderableWidget(Button.builder(t("import.folder"), b -> importFolder())
            .bounds(x, by, bw, 20).tooltip(Tooltip.create(t("import.folder.tip"))).build());
        addRenderableWidget(Button.builder(t("folder"), b -> {
            try {
                java.nio.file.Files.createDirectories(store().dir().resolve("import"));
                Mc.openFolder(store().dir());
            } catch (Exception e) { status = t("failed", e.getMessage()); rebuildWidgets(); }
        }).bounds(x + bw + 4, by, bw, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
            .bounds(x + 2 * (bw + 4), by, w - 2 * (bw + 4), 20).build());
    }

    private void row(Lineup l, int x, int y, int w) {
        boolean builtin = store().isBuiltin(l), hidden = store().isHidden(l);
        boolean sel = selected.contains(l.id);
        addRenderableWidget(Button.builder(Component.literal(sel ? "§a✔" : "§8□"), b -> {
            if (!selected.remove(l.id)) selected.add(l.id);
            rebuildWidgets();
        }).bounds(x, y, 20, 20).tooltip(Tooltip.create(t("select"))).build());

        int bx = x + 22, actions = 3 * 46, nameW = w - 22 - actions;
        if (l.id.equals(renaming)) {
            EditBox box = new EditBox(font, bx, y, nameW, 20, t("rename"));
            box.setMaxLength(64);
            box.setValue(renameText);
            box.setResponder(v -> renameText = v);
            addRenderableWidget(box);
            setFocused(box);
            addRenderableWidget(Button.builder(t("ok"), b -> {
                String n = renameText.strip();
                if (!n.isEmpty()) { l.name = n; store().saveLineups(); }
                renaming = null;
                rebuildWidgets();
            }).bounds(bx + nameW + 2, y, 66, 20).build());
            addRenderableWidget(Button.builder(t("cancel"), b -> { renaming = null; rebuildWidgets(); })
                .bounds(bx + nameW + 70, y, actions - 70, 20).build());
            return;
        }

        MutableComponent label = Component.empty();
        label.append(typeName(l.type));
        label.append(Component.literal(" " + (hidden ? "§8" : "§f") + font.plainSubstrByWidth(l.name == null ? "?" : l.name, nameW - 90)));
        String tech = l.tech == null ? "" : l.tech.describe();
        if (!tech.isEmpty()) label.append(Component.literal(" §7" + tech));
        if (hidden) label.append(Component.literal(" ")).append(t("hidden.tag"));
        Button name = Button.builder(label, b -> {
            if (builtin) return;
            renaming = l.id;
            renameText = l.name == null ? "" : l.name;
            deleteArmed = null;
            rebuildWidgets();
        }).bounds(bx, y, nameW, 20).tooltip(Tooltip.create(details(l, builtin))).build();
        addRenderableWidget(name);

        int ax = bx + nameW + 2;
        addRenderableWidget(Button.builder(hidden ? t("show") : t("hide"), b -> { store().setHidden(l, !hidden); rebuildWidgets(); })
            .bounds(ax, y, 44, 20).build());
        Button ren = addRenderableWidget(Button.builder(t("rename"), b -> {
            renaming = l.id; renameText = l.name == null ? "" : l.name; deleteArmed = null; rebuildWidgets();
        }).bounds(ax + 46, y, 44, 20).build());
        ren.active = !builtin;
        boolean armed = l.id.equals(deleteArmed);
        Button del = addRenderableWidget(Button.builder(armed ? t("delete.confirm") : t("delete"), b -> {
            if (!armed) { deleteArmed = l.id; rebuildWidgets(); return; }
            store().delete(l);
            selected.remove(l.id);
            deleteArmed = null;
            status = t("deleted", l.name);
            rebuildWidgets();
        }).bounds(ax + 92, y, 44, 20).tooltip(Tooltip.create(builtin ? t("delete.builtin") : t("delete.tip"))).build());
        del.active = !builtin;
    }

    private Component details(Lineup l, boolean builtin) {
        MutableComponent c = Component.literal("§e" + (l.name == null ? "?" : l.name) + "\n");
        c.append(Component.literal("§7" + l.map + " · ")).append(typeName(l.type));
        if (l.side != null && !l.side.isEmpty()) c.append(Component.literal(" §7· " + l.side));
        if (l.tech != null) c.append(Component.literal("\n§7" + l.tech.describe()));
        if (l.note != null && !l.note.isEmpty()) c.append(Component.literal("\n§f" + l.note));
        if (l.author != null && !l.author.isEmpty()) c.append(Component.literal("\n")).append(t("author", l.author));
        c.append(Component.literal("\n§8" + (builtin ? "builtin" : l.source) + (l.created > 0 ? " · " + new SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date(l.created)) : "")));
        if (!builtin) c.append(Component.literal("\n")).append(t("click.rename"));
        return c;
    }

    private static Component typeName(NadeType n) {
        return Component.literal("[" + n.zh + "]").withColor(n.color & 0xFFFFFF);
    }

    private void cancelEdits() { renaming = null; deleteArmed = null; }

    private void exportSelected() {
        List<Lineup> l = new ArrayList<>();
        for (Lineup x : store().forManage(null)) if (selected.contains(x.id)) l.add(x);
        share(l, "selected");
    }

    private void share(List<Lineup> l, String label) {
        minecraft.keyboardHandler.setClipboard(Store.export(l));
        try {
            var f = store().exportFile(label, l);
            status = t("exported.file", l.size(), f.getFileName().toString());
        } catch (Exception e) {
            status = t("exported", l.size());
        }
        rebuildWidgets();
    }

    private void importClip() {
        try {
            int[] r = store().merge(Store.parseImport(minecraft.keyboardHandler.getClipboard()));
            status = t("imported", r[0], r[1]);
        } catch (Exception e) {
            status = t("import.bad");
        }
        rebuildWidgets();
    }

    private void importFolder() {
        try {
            int[] r = store().importFolder();
            status = r[0] + r[3] == 0 ? t("import.folder.none") : t("import.folder.done", r[0], r[1], r[2], r[3]);
        } catch (Exception e) {
            status = t("failed", e.getMessage());
        }
        rebuildWidgets();
    }

    @Override
    public void onClose() {
        Mc.setScreen(parent);
    }
}
