package dev.celineup.core;

import java.util.ArrayList;
import java.util.List;

/**
 * CounterEmber grenade physics, fitted to ~1000 throws from match recordings (2026-12):
 * per tick the position advances by the velocity, then velocity *= 0.99 and vy -= 0.102.
 * On a hit the tangential part is kept at 0.75 and the normal part bounces back at 0.28 (floor) or 0.3 (walls);
 * a floor contact skips gravity for that tick. On the ground the speed falls to 0.792 a tick; smokes, decoys and
 * incendiaries go off when they stop (below ~0.12 blocks/tick), molotovs on the first floor contact, flashes and HEs after 40 ticks.
 */
public final class Physics {
    public static final double DRAG = 0.99;
    public static final double GRAVITY = 0.10197;
    public static double BOUNCE_T = 0.75;
    public static double BOUNCE_FLOOR = 0.28;
    public static double BOUNCE_WALL = 0.30;
    public static double GROUND_FRICTION = 0.792;
    public static double STOP_SPEED = 0.12;
    public static double GROUND_VY = 0.1;
    public static double RADIUS = 0.05;
    public static int FUSE_TICKS = 40;

    public record Hit(V3 pos, V3 normal) { }

    public interface Collider {
        /** First solid surface on the segment from-to, or null. */
        Hit clip(V3 from, V3 to);
    }

    public static final class Result {
        public final List<V3> points = new ArrayList<>();
        public final List<V3> bounces = new ArrayList<>();
        public V3 end;
        public int ticks;
    }

    private Physics() { }

    public static Result simulate(V3 origin, V3 v1, NadeType type, Collider c) {
        Result r = new Result();
        V3 p = origin, v = v1;
        r.points.add(p);
        boolean onGround = false;
        int max = type.end == NadeType.End.FUSE ? FUSE_TICKS : 240;
        for (int tick = 1; tick <= max; tick++) {
            boolean floor = false;
            if (onGround) {
                V3 next = p.add(new V3(v.x(), 0, v.z()));
                Hit h = c.clip(p, next);
                if (h != null && h.normal().y() < 0.7) { // rolled into a wall
                    p = h.pos().add(h.normal().mul(RADIUS));
                    V3 n = h.normal(); double vn = v.dot(n);
                    v = v.sub(n.mul(vn)).mul(BOUNCE_T).sub(n.mul(vn * BOUNCE_WALL));
                } else p = next;
                v = new V3(v.x() * GROUND_FRICTION, 0, v.z() * GROUND_FRICTION);
                if (c.clip(p, p.add(new V3(0, -0.2, 0))) == null) onGround = false; // rolled off an edge
                floor = onGround;
            } else {
                V3 next = p.add(v);
                Hit h = c.clip(p, next);
                if (h != null) {
                    V3 n = h.normal();
                    p = h.pos().add(n.mul(RADIUS));
                    floor = n.y() > 0.7;
                    r.bounces.add(p);
                    if (floor && type.end == NadeType.End.GROUND) {
                        r.points.add(p); r.end = p; r.ticks = tick;
                        return r;
                    }
                    double vn = v.dot(n);
                    v = v.sub(n.mul(vn)).mul(BOUNCE_T).sub(n.mul(vn * (floor ? BOUNCE_FLOOR : BOUNCE_WALL)));
                    if (floor && Math.abs(v.y()) < GROUND_VY) onGround = true;
                } else p = next;
                if (onGround) v = new V3(v.x() * GROUND_FRICTION, 0, v.z() * GROUND_FRICTION); // landed: rolling friction instead of drag
                else {
                    v = v.mul(DRAG);
                    if (!floor) v = v.sub(new V3(0, GRAVITY, 0));
                }
            }
            r.points.add(p);
            r.ticks = tick;
            if (onGround && v.hlen() < STOP_SPEED && type.end != NadeType.End.FUSE) break;
            if (p.y() < -200) break;
        }
        r.end = p;
        return r;
    }
}
