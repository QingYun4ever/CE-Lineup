package dev.celineup.mc;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
//#if MC >= 26.1
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
//#else
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
//#endif
//#if MC >= 26.1
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
//#else
import net.minecraft.client.gui.GuiGraphics;
//#endif
//#if MC >= 1.21.11 && MC < 26.1
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
//#endif
//#if MC >= 1.21.11
import net.minecraft.gizmos.GizmoProperties;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
//#endif

import java.util.function.Consumer;
import java.util.function.Supplier;

/** Everything whose API differs between Minecraft versions: key mappings, the world render hook, the HUD hook. */
public final class Platform {
    private Platform() { }

    //#if MC >= 1.21.9
    private static KeyMapping.Category category;
    //#endif

    public static KeyMapping key(String name, int glfwKey) {
        //#if MC >= 26.3
        if (category == null) category = KeyMapping.Category.register(Mc.id("keys"));
        KeyMapping k = new KeyMapping("key.celineup." + name, InputConstants.Type.KEYBOARD, glfwKey, category);
        //#elif MC >= 1.21.9
        if (category == null) category = KeyMapping.Category.register(Mc.id("keys"));
        KeyMapping k = new KeyMapping("key.celineup." + name, InputConstants.Type.KEYSYM, glfwKey, category);
        //#else
        KeyMapping k = new KeyMapping("key.celineup." + name, InputConstants.Type.KEYSYM, glfwKey, "key.categories.celineup");
        //#endif
        //#if MC >= 26.1
        return KeyMappingHelper.registerKeyMapping(k);
        //#else
        return KeyBindingHelper.registerKeyBinding(k);
        //#endif
    }

    /** 2D drawing used by the HUD, over this version's GUI graphics class. */
    public interface Gfx {
        int width();
        int height();
        void fill(int x1, int y1, int x2, int y2, int argb);
        void text(String s, int x, int y, int argb);
        int textWidth(String s);
    }

    public static void hud(Consumer<Gfx> drawer) {
        //#if MC >= 26.1
        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, Mc.id("guide"), (g, delta) -> drawer.accept(gfx(g)));
        //#else
        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, Mc.id("guide"), (g, delta) -> drawer.accept(gfx(g)));
        //#endif
    }

    //#if MC >= 26.1
    private static Gfx gfx(GuiGraphicsExtractor g) {
    //#else
    private static Gfx gfx(GuiGraphics g) {
    //#endif
        Font font = Minecraft.getInstance().font;
        return new Gfx() {
            public int width() { return g.guiWidth(); }
            public int height() { return g.guiHeight(); }
            public void fill(int x1, int y1, int x2, int y2, int argb) { g.fill(x1, y1, x2, y2, argb); }
            //#if MC >= 26.1
            public void text(String s, int x, int y, int argb) { g.text(font, s, x, y, argb, true); }
            //#else
            public void text(String s, int x, int y, int argb) { g.drawString(font, s, x, y, argb, true); }
            //#endif
            public int textWidth(String s) { return font.width(s); }
        };
    }

    /**
     * Calls build(partialTick) once per frame, then draws what supplier returns.
     */
    public static void world(Consumer<Float> build, Supplier<Draw> draw) {
        //#if MC >= 26.1
        LevelRenderEvents.BEFORE_GIZMOS.register(ctx -> {
            Minecraft mc = Minecraft.getInstance();
            build.accept(mc.getDeltaTracker().getGameTimeDeltaPartialTick(false));
            Draw d = draw.get();
            if (d.isEmpty()) return;
            //#if MC >= 26.2
            try (var c = ctx.levelRenderer().collectPerFrameRenderThreadGizmos()) {
            //#else
            try (var c = ctx.levelRenderer().collectPerFrameGizmos()) {
            //#endif
                emit(d);
            }
        });
        //#elif MC >= 1.21.11
        // before the debug renderer emits its gizmos, which is before they are finalized for this frame
        WorldRenderEvents.BEFORE_DEBUG_RENDER.register(ctx -> {
            Minecraft mc = Minecraft.getInstance();
            build.accept(mc.getDeltaTracker().getGameTimeDeltaPartialTick(false));
            Draw d = draw.get();
            if (d.isEmpty()) return;
            try (var c = ctx.worldRenderer().collectPerFrameGizmos()) {
                emit(d);
            }
        });
        //#else
        LegacyRender.register(build, draw);
        //#endif
    }

    //#if MC >= 1.21.11
    private static void emit(Draw d) {
        for (Draw.Circle c : d.circles) top(Gizmos.circle(Mc.vec(c.c()), c.r(), GizmoStyle.strokeAndFill(c.stroke(), c.width(), c.fill())), c.top());
        for (Draw.Quad q : d.quads) top(Gizmos.rect(Mc.vec(q.a()), Mc.vec(q.b()), Mc.vec(q.c()), Mc.vec(q.d()), GizmoStyle.fill(q.argb())), q.top());
        for (Draw.Line l : d.lines) top(Gizmos.line(Mc.vec(l.a()), Mc.vec(l.b()), l.argb(), l.width()), l.top());
        for (Draw.Point p : d.points) top(Gizmos.point(Mc.vec(p.p()), p.argb(), p.size()), p.top());
        for (Draw.Text t : d.texts) top(Gizmos.billboardText(t.s(), Mc.vec(t.p()), TextGizmo.Style.forColorAndCentered(t.argb()).withScale(t.scale())), t.top());
    }

    private static void top(GizmoProperties p, boolean top) { if (top) p.setAlwaysOnTop(); }
    //#endif
}
