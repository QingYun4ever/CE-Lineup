package dev.celineup.mc;

import dev.celineup.core.Calibration;
import dev.celineup.core.NadeType;
import dev.celineup.core.Physics;
import dev.celineup.core.PlayerSnap;
import dev.celineup.core.ThrowRecord;
import dev.celineup.core.V3;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Follows thrown grenades (item_display entities carrying a CE grenade) from the server's position packets,
 * and recognises our own throws by matching the spawn point against our recent eye positions.
 */
public final class Tracker {
    private static final int HISTORY = 60;

    public final ArrayDeque<PlayerSnap> snaps = new ArrayDeque<>();
    private final Map<Integer, ThrowRecord> live = new HashMap<>();
    private final Map<Integer, Integer> unknownTries = new HashMap<>();
    public final List<ThrowRecord> recentOwn = new ArrayList<>();
    public final List<ThrowRecord> recentAll = new ArrayList<>();
    private long tick;

    public interface Listener { void ownThrowDone(ThrowRecord t, boolean calibrated); }

    private final Listener listener;
    private Calibration calib;

    public void setCalib(Calibration c) { calib = c; }

    public Tracker(Calibration calib, Listener listener) { this.calib = calib; this.listener = listener; }

    /** Entity id of our newest grenade still in the air (or lying there before it goes off), or -1. */
    public int ownFlying() {
        ThrowRecord best = null;
        for (ThrowRecord t : live.values()) if (t.own && (best == null || t.startMs > best.startMs)) best = t;
        return best == null ? -1 : best.entityId;
    }

    public ThrowRecord lastOwn() { return recentOwn.isEmpty() ? null : recentOwn.get(recentOwn.size() - 1); }

    public void clear() { live.clear(); unknownTries.clear(); snaps.clear(); }

    /** Called at the end of every client tick. */
    public void tick(Minecraft mc) {
        tick++;
        LocalPlayer p = mc.player;
        if (p == null) return;
        NadeType held = Mc.nadeOf(p.getMainHandItem());
        snaps.addLast(new PlayerSnap(tick, System.currentTimeMillis(), Mc.v(p.position()), p.getEyeHeight(), p.getYRot(), p.getXRot(),
            Mc.v(p.getDeltaMovement()), p.onGround(), p.isShiftKeyDown(), p.isSprinting(),
            mc.options.keyJump.isDown(), mc.options.keyAttack.isDown(), mc.options.keyUse.isDown(), held));
        while (snaps.size() > HISTORY) snaps.removeFirst();
        long now = System.currentTimeMillis();
        for (Iterator<Map.Entry<Integer, ThrowRecord>> it = live.entrySet().iterator(); it.hasNext(); ) {
            ThrowRecord t = it.next().getValue();
            if (now - t.startMs > 30_000) { it.remove(); finish(t); }
        }
    }

    public void onAdd(Entity e) {
        if (!(e instanceof Display.ItemDisplay)) return;
        ThrowRecord t = new ThrowRecord();
        t.entityId = e.getId();
        t.startMs = System.currentTimeMillis();
        t.spawn = Mc.v(e.position());
        live.put(e.getId(), t);
        Debug.spawn(e.getId(), t.spawn);
    }

    /** A position packet (sync or teleport) for an entity: its server position is in the position codec. */
    public void onMove(Entity e, String kind) {
        if (e == null) return;
        ThrowRecord t = live.get(e.getId());
        if (t == null) return;
        Debug.move(e.getId(), kind, Mc.v(e.getPositionCodec().getBase()), t.type);
        if (t.type == null) {
            NadeType type = e instanceof Display.ItemDisplay d ? Mc.nadeOf(d.getItemStack()) : null;
            if (type == null) {
                int n = unknownTries.merge(e.getId(), 1, Integer::sum);
                if (n >= 3) { live.remove(e.getId()); unknownTries.remove(e.getId()); }
                return;
            }
            unknownTries.remove(e.getId());
            t.type = type;
            matchOwn(t);
        }
        V3 p = Mc.v(e.getPositionCodec().getBase());
        if (t.path.isEmpty() || t.path.get(t.path.size() - 1).dist(p) > 1e-6 || t.path.size() < 2) t.path.add(p);
    }

    public void onRemove(int id) {
        ThrowRecord t = live.remove(id);
        unknownTries.remove(id);
        if (t != null) { Debug.remove(id); finish(t); }
    }

    private void matchOwn(ThrowRecord t) {
        // the server spawns the grenade at the eye position we last sent: take the closest snapshot,
        // and among equally close ones (standing still) the latest
        double bd = 1e9;
        for (PlayerSnap s : snaps) if (s.held() != null && s.held().sameFamily(t.type)) bd = Math.min(bd, s.eye().dist(t.spawn));
        if (bd > 0.75) return;
        PlayerSnap best = null;
        for (PlayerSnap s : snaps)
            if (s.held() != null && s.held().sameFamily(t.type) && s.eye().dist(t.spawn) <= bd + 0.02) best = s;
        if (best == null) return;
        t.own = true;
        t.snap = best;
        for (PlayerSnap s : snaps) if (s.tick() <= best.tick() && s.onGround()) t.lastGround = s;
        boolean att = false, use = false;
        for (PlayerSnap s : snaps) if (s.tick() <= best.tick() && s.tick() > best.tick() - 20) { att |= s.attackKey(); use |= s.useKey(); }
        t.button = att && use ? "both" : att ? "left" : use ? "right" : "";
    }

    private void finish(ThrowRecord t) {
        if (t.type == null || t.path.isEmpty()) return;
        t.ended = true;
        t.end = t.path.get(t.path.size() - 1);
        recentAll.add(t);
        while (recentAll.size() > 30) recentAll.remove(0);
        if (!t.own) { Debug.unmatched(t, snaps); return; }
        Debug.throwDone(t, calib, snaps); // before this throw goes into the calibration
        recentOwn.add(t);
        while (recentOwn.size() > 10) recentOwn.remove(0);
        boolean cal = false;
        V3 v1 = t.v1();
        if (v1 != null && t.path.size() >= 3) {
            // only clean first ticks: the third step must follow from the second without a bounce
            V3 d2 = t.path.get(1).sub(t.path.get(0)), d3 = t.path.get(2).sub(t.path.get(1));
            V3 exp = new V3(d2.x() * Physics.DRAG, d2.y() * Physics.DRAG - Physics.GRAVITY, d2.z() * Physics.DRAG);
            if (exp.dist(d3) < 0.01) {
                Calibration.Sample s = new Calibration.Sample();
                s.look = t.snap.look().arr();
                s.pv = t.snap.vel().arr();
                s.v1 = v1.arr();
                s.off = t.origin().sub(t.snap.eye()).arr();
                s.button = t.button;
                s.onGround = t.snap.onGround();
                calib.add(s);
                cal = true;
            }
        }
        listener.ownThrowDone(t, cal);
    }
}
