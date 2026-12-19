package dev.celineup.mc;

import com.mojang.blaze3d.platform.InputConstants;
import dev.celineup.CeLineup;
import dev.celineup.core.Physics;
import dev.celineup.core.V3;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;

import java.util.List;

/**
 * Camera takeover for practice rooms, while a key is held:
 *  - free look (Left Alt): the camera turns with the mouse, the player's real aim stays locked (nothing is sent);
 *  - grenade view (V, holding a grenade): the camera rides the predicted flight to the landing and stays there.
 * Off everywhere else: Gate decides, and leaving a practice room drops it at once.
 */
public final class CamCtl {
    public enum Mode { NONE, FREE, NADE }

    public static Mode mode = Mode.NONE;
    private static float yaw, pitch;
    private static long nadeStart;
    private static KeyMapping keyFree, keyNade;
    private static final double NADE_SPEED = 1.5;   // flight ticks per real tick in the grenade view

    /** What the camera should show this frame. */
    public record View(V3 pos, float yaw, float pitch, boolean detached) { }

    private CamCtl() { }

    public static void init() {
        keyFree = Platform.key("freelook", InputConstants.KEY_LALT);
        keyNade = Platform.key("nadeview", InputConstants.KEY_V);
    }

    /** Every client tick. */
    public static void tick(Minecraft mc, boolean allowed) {
        Mode want = Mode.NONE;
        if (allowed && mc.player != null && Mc.screen() == null) {
            Guide.Pred pr = CeLineup.guide.lastPred;
            boolean held = Mc.nadeOf(mc.player.getMainHandItem()) != null;
            if (keyNade.isDown() && held && pr != null && pr.path() != null && pr.path().size() > 1) want = Mode.NADE;
            else if (keyFree.isDown()) want = Mode.FREE;
        }
        if (want != mode) {
            if (want == Mode.FREE && mc.player != null) { yaw = mc.player.getYRot(); pitch = mc.player.getXRot(); }
            if (want == Mode.NADE) nadeStart = System.nanoTime();
            mode = want;
        }
    }

    public static void off() { mode = Mode.NONE; }

    /** Mouse turning of an entity; true = taken (the player's own rotation does not change). */
    public static boolean onTurn(Entity e, double dx, double dy) {
        if (mode == Mode.NONE || e != Minecraft.getInstance().player) return false;
        if (!Gate.allowed()) { mode = Mode.NONE; return false; }
        if (mode == Mode.FREE) {
            yaw += (float) (dx * 0.15);
            pitch = Math.max(-90f, Math.min(90f, pitch + (float) (dy * 0.15)));
        }
        return true;
    }

    /** Called by the camera mixin after the camera was placed on the player; null = leave it. */
    public static View view(boolean detached) {
        if (mode == Mode.NONE) return null;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || !Gate.allowed(mc)) { mode = Mode.NONE; return null; }
        float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
        V3 eye = Mc.v(mc.player.getEyePosition(partial));
        Physics.Collider col = Mc.collider(mc.level);
        if (mode == Mode.FREE) {
            if (!detached) return new View(eye, yaw, pitch, false);
            // third person: orbit around the head along the free look direction, pulled in before walls
            V3 back = V3.look(yaw, pitch).mul(-4);
            return new View(clipped(col, eye, eye.add(back)), yaw, pitch, true);
        }
        Guide.Pred pr = CeLineup.guide.lastPred;
        if (pr == null || pr.path() == null || pr.path().size() < 2) return null;
        List<V3> path = pr.path();
        double t = (System.nanoTime() - nadeStart) / 50_000_000.0 * NADE_SPEED;
        int last = path.size() - 1;
        if (t < last) {
            int i = (int) Math.floor(t);
            double f = t - i;
            V3 a = path.get(i), b = path.get(Math.min(last, i + 1));
            V3 p = a.add(b.sub(a).mul(f));
            V3 dir = b.sub(a);
            if (dir.len() < 1e-3) dir = path.get(last).sub(p);
            dir = dir.norm();
            // a little behind and above the grenade, looking along its flight and, near the end, at the landing
            V3 cam = clipped(col, p, p.sub(dir.mul(1.2)).add(new V3(0, 0.3, 0)));
            V3 look = dir.mul(Math.max(0, 1 - t / last)).add(pr.end().sub(cam).norm().mul(Math.min(1, t / last))).norm();
            return new View(cam, (float) look.yaw(), (float) look.pitch(), true);
        }
        // landed: hover behind and above the landing spot, looking at it
        V3 end = pr.end();
        V3 h = end.sub(path.get(0));
        V3 dir = new V3(h.x(), 0, h.z()).norm();
        if (dir.len() < 0.5) dir = V3.look(mc.player.getYRot(), 0);
        V3 cam = clipped(col, end.add(new V3(0, 0.6, 0)), end.sub(dir.mul(4.5)).add(new V3(0, 2.8, 0)));
        V3 look = end.sub(cam).norm();
        return new View(cam, (float) look.yaw(), (float) look.pitch(), true);
    }

    private static V3 clipped(Physics.Collider col, V3 from, V3 to) {
        Physics.Hit h = col.clip(from, to);
        if (h == null) return to;
        V3 d = to.sub(from);
        double len = d.len();
        if (len < 1e-6) return from;
        double hit = h.pos().sub(from).len();
        return from.add(d.mul(Math.max(0, hit - 0.3) / len));
    }

    public static String hudLine() {
        return switch (mode) {
            case FREE -> "§b自由视角 §7· 瞄准已锁定，松开键回来";
            case NADE -> "§b道具视角 §7· 松开键回来";
            default -> null;
        };
    }
}
