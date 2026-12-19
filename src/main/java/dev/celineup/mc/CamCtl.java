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
 * Camera takeover for practice rooms:
 *  - free camera (toggle, F6), like Tweakeroo's: the camera leaves the body and flies through walls with WASD,
 *    jump/sneak for up/down and sprint for speed; the player stands still (its movement input is zeroed, so
 *    nothing moves on the server) and keeps its aim;
 *  - grenade view (hold V with a grenade): the camera rides the predicted flight to the landing and stays there.
 * Off everywhere else: Gate decides, and leaving a practice room drops it at once.
 */
public final class CamCtl {
    public enum Mode { NONE, FREE, NADE }

    public static Mode mode = Mode.NONE;
    private static float yaw, pitch;
    private static int followId = -1, followGone;     // the real grenade followed in the grenade view
    private static V3 followCur, followDir;
    private static V3 camPos, camPrev;                // free camera, per tick (interpolated per frame)
    private static boolean freeOn;                     // free camera toggled on
    private static net.minecraft.world.entity.player.Input keys = net.minecraft.world.entity.player.Input.EMPTY;
    private static long nadeStart;
    private static KeyMapping keyFree, keyNade;
    private static final double NADE_SPEED = 1.5;   // flight ticks per real tick in the grenade view

    /** What the camera should show this frame. */
    public record View(V3 pos, float yaw, float pitch, boolean detached) { }

    private CamCtl() { }

    public static void init() {
        keyFree = Platform.key("freecam", InputConstants.KEY_F6);
        keyNade = Platform.key("nadeview", InputConstants.KEY_V);
    }

    /** Every client tick. */
    public static void tick(Minecraft mc, boolean allowed) {
        while (keyFree.consumeClick()) freeOn = !freeOn && allowed;
        if (!allowed || mc.player == null) freeOn = false;
        Mode want = freeOn ? Mode.FREE : Mode.NONE;
        if (allowed && mc.player != null && Mc.screen() == null) {
            Guide.Pred pr = CeLineup.guide.lastPred;
            boolean held = Mc.nadeOf(mc.player.getMainHandItem()) != null;
            int fly = CeLineup.tracker.ownFlying();
            if (keyNade.isDown() && (fly >= 0 || followId >= 0)) {
                // thrown: ride the real grenade (kept on its last place for a moment after it is gone)
                if (fly >= 0 && fly != followId) { followId = fly; followDir = null; followCur = null; }
                want = Mode.NADE;
            } else if (keyNade.isDown() && held && pr != null && pr.path() != null && pr.path().size() > 1) want = Mode.NADE;
        }
        if (!keyNade.isDown() || want != Mode.NADE) followId = -1;
        if (followId >= 0 && mc.level != null) {
            Entity e = mc.level.getEntity(followId);
            if (e != null) {
                V3 now = Mc.v(e.position());
                if (followCur != null && now.dist(followCur) > 0.02) followDir = now.sub(followCur).norm();
                followCur = now;
                followGone = 0;
            } else if (++followGone > 30) followId = -1;
        }
        if (want != mode) {
            if (want == Mode.FREE && mc.player != null) {
                yaw = mc.player.getYRot(); pitch = mc.player.getXRot();
                camPos = camPrev = Mc.v(mc.player.getEyePosition());
            }
            if (want == Mode.NADE) nadeStart = System.nanoTime();
            mode = want;
        }
        if (mode == Mode.FREE) moveCamera();
    }

    /** Free camera flight, once a tick: noclip, relative to where the camera looks horizontally. */
    private static void moveCamera() {
        camPrev = camPos;
        V3 fwd = V3.look(yaw, 0), right = new V3(-fwd.z(), 0, fwd.x());
        V3 d = V3.ZERO;
        if (keys.forward()) d = d.add(fwd);
        if (keys.backward()) d = d.sub(fwd);
        if (keys.right()) d = d.add(right);
        if (keys.left()) d = d.sub(right);
        if (keys.jump()) d = d.add(V3.UP);
        if (keys.shift()) d = d.sub(V3.UP);
        if (d.len() > 1e-6) camPos = camPos.add(d.norm().mul(keys.sprint() ? 1.2 : 0.45));
    }

    /** True while the player's own movement input must be dropped (the free camera takes the keys). */
    public static boolean takesMovement() { return mode == Mode.FREE; }

    /** The movement keys of this tick, read by the input mixin before it clears them for the player. */
    public static void feed(net.minecraft.world.entity.player.Input in) { keys = in; }

    public static void off() { mode = Mode.NONE; freeOn = false; followId = -1; }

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
            if (camPos == null) camPos = camPrev = eye;
            V3 p = camPrev.add(camPos.sub(camPrev).mul(partial));
            return new View(p, yaw, pitch, true);
        }
        if (followId >= 0) {
            Entity e = mc.level.getEntity(followId);
            V3 p = e != null ? Mc.v(e.getPosition(partial)) : followCur;
            if (p != null) {
                V3 dir = followDir != null ? followDir : V3.look(mc.player.getYRot(), mc.player.getXRot());
                V3 flat = new V3(dir.x(), 0, dir.z());
                if (flat.len() < 0.2) flat = V3.look(mc.player.getYRot(), 0);
                // behind and a bit above the grenade, looking at it
                V3 cam = clipped(col, p.add(new V3(0, 0.3, 0)), p.sub(flat.norm().mul(2.6)).add(new V3(0, 1.0, 0)));
                V3 look = p.sub(cam).norm();
                return new View(cam, (float) look.yaw(), (float) look.pitch(), true);
            }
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
            case FREE -> "§b观察者视角 §7· WASD/空格/Shift 飞，疾跑加速 · 人物原地不动 · 再按一次退出";
            case NADE -> followId >= 0 ? "§b道具视角 · 跟随刚扔出的道具 §7· 松开键回来" : "§b道具视角 · 预演轨迹 §7· 松开键回来";
            default -> null;
        };
    }
}
