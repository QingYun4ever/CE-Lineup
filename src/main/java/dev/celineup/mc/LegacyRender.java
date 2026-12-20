package dev.celineup.mc;
//#if MC < 1.21.11

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.celineup.core.V3;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
//#if MC >= 1.21.9
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
//#else
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
//#endif

import java.util.HashMap;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** World drawing for versions without gizmos (before 1.21.11): lines, discs and billboard text into our own buffers. */
public final class LegacyRender {
    private LegacyRender() { }

    private static final RenderPipeline LINES_TOP = RenderPipelines.register(RenderPipeline.builder(RenderPipelines.LINES_SNIPPET)
        .withLocation(Mc.id("pipeline/lines_top"))
        .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
        .withDepthWrite(false)
        .build());
    private static final Map<Integer, RenderType> TYPES = new HashMap<>();
    private static MultiBufferSource.BufferSource buffers;

    private static RenderType lines(boolean top, float width) {
        int w = Math.max(1, Math.round(width * 2)); // half-pixel steps
        return TYPES.computeIfAbsent((top ? 1000 : 0) + w, k -> RenderType.create("celineup_lines_" + k, 1536, false, true,
            top ? LINES_TOP : RenderPipelines.LINES,
            RenderType.CompositeState.builder()
                .setLineState(new RenderStateShard.LineStateShard(OptionalDouble.of(w / 2.0)))
                .setLayeringState(RenderStateShard.VIEW_OFFSET_Z_LAYERING)
                .createCompositeState(false)));
    }

    public static void register(Consumer<Float> build, Supplier<Draw> draw) {
        //#if MC >= 1.21.9
        WorldRenderEvents.BEFORE_DEBUG_RENDER.register(ctx -> render(build, draw, ctx.matrices()));
        //#else
        WorldRenderEvents.BEFORE_DEBUG_RENDER.register(ctx -> render(build, draw, ctx.matrixStack()));
        //#endif
    }

    private static void render(Consumer<Float> build, Supplier<Draw> draw, PoseStack given) {
        Minecraft mc = Minecraft.getInstance();
        build.accept(mc.getDeltaTracker().getGameTimeDeltaPartialTick(false));
        Draw d = draw.get();
        if (d.isEmpty()) return;
        if (buffers == null) buffers = MultiBufferSource.immediate(new ByteBufferBuilder(1 << 18));
        Camera cam = mc.gameRenderer.getMainCamera();
        Vec3 c = cam.getPosition();
        PoseStack ps = given != null ? given : new PoseStack();
        PoseStack.Pose pose = ps.last();

        for (Draw.Circle ci : d.circles) {
            if ((ci.fill() >>> 24) != 0) {
                VertexConsumer q = buffers.getBuffer(RenderType.debugQuads());
                V3 m = ci.c();
                for (int i = 0; i < 20; i++) {
                    double t0 = i * Math.PI / 10, t1 = (i + 1) * Math.PI / 10;
                    vtx(q, pose, c, m, ci.fill());
                    vtx(q, pose, c, m, ci.fill());
                    vtx(q, pose, c, m.add(new V3(Math.cos(t1) * ci.r(), 0, Math.sin(t1) * ci.r())), ci.fill());
                    vtx(q, pose, c, m.add(new V3(Math.cos(t0) * ci.r(), 0, Math.sin(t0) * ci.r())), ci.fill());
                }
            }
            if ((ci.stroke() >>> 24) != 0) {
                V3 prev = null;
                for (int i = 0; i <= 20; i++) {
                    double t = i * Math.PI / 10;
                    V3 p = ci.c().add(new V3(Math.cos(t) * ci.r(), 0, Math.sin(t) * ci.r()));
                    if (prev != null) line(pose, c, prev, p, ci.stroke(), ci.width(), ci.top());
                    prev = p;
                }
            }
        }
        if (!d.quads.isEmpty()) {
            VertexConsumer q = buffers.getBuffer(RenderType.debugQuads());
            for (Draw.Quad x : d.quads) {
                vtx(q, pose, c, x.a(), x.argb());
                vtx(q, pose, c, x.b(), x.argb());
                vtx(q, pose, c, x.c(), x.argb());
                vtx(q, pose, c, x.d(), x.argb());
            }
        }
        for (Draw.Line l : d.lines) line(pose, c, l.a(), l.b(), l.argb(), l.width(), l.top());
        for (Draw.Point p : d.points) {
            double s = 0.012 * p.size();
            for (V3 ax : new V3[]{new V3(s, 0, 0), new V3(0, s, 0), new V3(0, 0, s)})
                line(pose, c, p.p().sub(ax), p.p().add(ax), p.argb(), 3f, p.top());
        }
        Font font = mc.font;
        for (Draw.Text t : d.texts) {
            ps.pushPose();
            ps.translate(t.p().x() - c.x, t.p().y() - c.y, t.p().z() - c.z);
            ps.mulPose(cam.rotation());
            float s = t.scale() / 16f;
            ps.scale(s, -s, s);
            font.drawInBatch(t.s(), -font.width(t.s()) / 2f, 0, t.argb(), false, ps.last().pose(), buffers,
                t.top() ? Font.DisplayMode.SEE_THROUGH : Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
            ps.popPose();
        }
        buffers.endBatch();
    }

    private static void vtx(VertexConsumer q, PoseStack.Pose pose, Vec3 c, V3 p, int argb) {
        q.addVertex(pose, (float) (p.x() - c.x), (float) (p.y() - c.y), (float) (p.z() - c.z)).setColor(argb);
    }

    private static void line(PoseStack.Pose pose, Vec3 c, V3 a, V3 b, int argb, float width, boolean top) {
        VertexConsumer v = buffers.getBuffer(lines(top, width));
        V3 n = b.sub(a).norm();
        v.addVertex(pose, (float) (a.x() - c.x), (float) (a.y() - c.y), (float) (a.z() - c.z)).setColor(argb).setNormal(pose, (float) n.x(), (float) n.y(), (float) n.z());
        v.addVertex(pose, (float) (b.x() - c.x), (float) (b.y() - c.y), (float) (b.z() - c.z)).setColor(argb).setNormal(pose, (float) n.x(), (float) n.y(), (float) n.z());
    }
}
//#endif
