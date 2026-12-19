package dev.celineup.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

/**
 * Inverse lineups: from a target landing spot, find where to stand and how to aim so the grenade lands there,
 * preferring throws that are hard to get wrong:
 *  - stand spots pressed into a wall corner (the position is then exact),
 *  - aim on a landmark (an outer block corner that stands out against what is behind it),
 *  - small spread of the landing when the aim is 0.25 deg off or the feet 0.12 blocks off.
 * Pure Java over a World snapshot, so it runs off the client thread and can be tested offline.
 */
public final class Solver {
    /** A read-only block snapshot. */
    public interface World {
        /** Grenade collision (barriers do not count). */
        Physics.Collider collider();
        /** Blocks a player (barriers count). */
        boolean playerSolid(int x, int y, int z);
        /** Something you can see and aim at. */
        boolean visual(int x, int y, int z);
        /** Block name for descriptions. */
        String name(int x, int y, int z);
    }

    public static final class Params {
        public V3 target;
        public double tolerance = 1.0;     // landing within this many blocks of the target counts
        public V3 center;                  // search stand spots around here (the player)
        public double radius = 24;
        public NadeType type;
        public List<Calibration.Model> models;
        public double eyeStand = 1.62, eyeCrouch = 1.27;
        public boolean crouch = true;
        public long budgetMs = 20_000;
        public int max = 5;
        public int threads = Math.max(1, Runtime.getRuntime().availableProcessors() - 2);
    }

    public static final class Solution {
        public V3 feet, eye, aimPoint;
        public boolean crouch;
        public String corner;              // "东北" etc. when pressed into a corner, else null
        public Calibration.Model model;
        public float yaw, pitch;
        public Physics.Result result;
        public double error, spread, score;
        public String landmark;            // how to aim, e.g. "stone 的左上角"
    }

    public interface Progress {
        void update(int done, int total, int found);
        boolean cancelled();
    }

    private record Stand(V3 feet, String corner, double dist) { }

    private final World w;
    private final Params p;
    private final Physics.Collider col;
    private final long deadline;

    private Solver(World w, Params p) {
        this.w = w; this.p = p; this.col = w.collider();
        this.deadline = System.currentTimeMillis() + p.budgetMs;
    }

    public static List<Solution> solve(World w, Params p, Progress pr) {
        return new Solver(w, p).run(pr);
    }

    private List<Solution> run(Progress pr) {
        List<Stand> stands = stands();
        List<Solution> found = java.util.Collections.synchronizedList(new ArrayList<>());
        AtomicInteger done = new AtomicInteger();
        java.util.concurrent.ForkJoinPool pool = new java.util.concurrent.ForkJoinPool(p.threads);
        try {
            pool.submit(() -> IntStream.range(0, stands.size()).parallel().forEach(i -> {
                if (pr.cancelled() || System.currentTimeMillis() > deadline) return;
                Stand s = stands.get(i);
                for (boolean crouch : p.crouch ? new boolean[]{false, true} : new boolean[]{false})
                    for (Calibration.Model m : p.models) {
                        Solution sol = solveAt(s, crouch, m);
                        if (sol != null) found.add(sol);
                    }
                pr.update(done.incrementAndGet(), 2 * stands.size(), found.size());
            })).get();
            // phase 2: landmarks seen from the best plain throws, tried from every stand spot
            List<Solution> plain = new ArrayList<>(found);
            plain.sort(Comparator.comparingDouble(s -> s.score));
            java.util.Map<Long, Mark> marks = new java.util.concurrent.ConcurrentHashMap<>();
            pool.submit(() -> plain.subList(0, Math.min(24, plain.size())).parallelStream().forEach(s -> collectMarks(s, marks))).get();
            List<Mark> ml = new ArrayList<>(marks.values());
            AtomicInteger done2 = new AtomicInteger();
            pool.submit(() -> IntStream.range(0, stands.size()).parallel().forEach(i -> {
                if (pr.cancelled() || System.currentTimeMillis() > deadline) return;
                Stand s = stands.get(i);
                for (Mark mk : ml)
                    for (boolean crouch : p.crouch ? new boolean[]{false, true} : new boolean[]{false})
                        for (Calibration.Model m : p.models) {
                            Solution sol = onMark(s, crouch, m, mk);
                            if (sol != null) found.add(sol);
                        }
                pr.update(stands.size() + done2.incrementAndGet(), 2 * stands.size(), found.size());
            })).get();
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            pool.shutdown();
        }
        return pick(new ArrayList<>(found));
    }

    // ---- stand spots ----

    private List<Stand> stands() {
        List<Stand> out = new ArrayList<>();
        int r = (int) Math.ceil(p.radius);
        int cx = (int) Math.floor(p.center.x()), cz = (int) Math.floor(p.center.z());
        int y0 = (int) Math.floor(Math.min(p.center.y(), p.target.y())) - 10, y1 = (int) Math.floor(Math.max(p.center.y(), p.target.y())) + 12;
        for (int x = cx - r; x <= cx + r; x++)
            for (int z = cz - r; z <= cz + r; z++) {
                if (Math.hypot(x + 0.5 - p.center.x(), z + 0.5 - p.center.z()) > p.radius) continue;
                double toTarget = Math.hypot(x + 0.5 - p.target.x(), z + 0.5 - p.target.z());
                if (toTarget < 3) continue;
                for (int y = y1; y >= y0; y--) {
                    if (!w.playerSolid(x, y - 1, z) || w.playerSolid(x, y, z) || w.playerSolid(x, y + 1, z)) continue;
                    double d = Math.hypot(x + 0.5 - p.center.x(), z + 0.5 - p.center.z()) + Math.abs(y - p.center.y());
                    // pressed into a corner: both walls next to the corner at body height
                    for (int sx = -1; sx <= 1; sx += 2)
                        for (int sz = -1; sz <= 1; sz += 2) {
                            boolean wx = w.playerSolid(x + sx, y, z) || w.playerSolid(x + sx, y + 1, z);
                            boolean wz = w.playerSolid(x, y, z + sz) || w.playerSolid(x, y + 1, z + sz);
                            if (!wx || !wz) continue;
                            V3 feet = new V3(x + (sx < 0 ? 0.3 : 0.7), y, z + (sz < 0 ? 0.3 : 0.7));
                            out.add(new Stand(feet, (sz < 0 ? "北" : "南") + (sx < 0 ? "西" : "东"), d));
                        }
                    out.add(new Stand(new V3(x + 0.5, y, z + 0.5), null, d + 0.5));
                }
            }
        reachable(out);
        // corners first, near ones first
        out.sort(Comparator.comparingDouble(s -> (s.corner == null ? 1000 : 0) + s.dist));
        return out;
    }

    /** Keeps the stand spots a player can walk to from the centre: steps up one block, drops any height. */
    private void reachable(List<Stand> out) {
        int cx = (int) Math.floor(p.center.x()), cy = (int) Math.floor(p.center.y() + 0.01), cz = (int) Math.floor(p.center.z());
        int r = (int) Math.ceil(p.radius) + 2;
        java.util.Set<Long> ok = new java.util.HashSet<>();
        java.util.ArrayDeque<int[]> q = new java.util.ArrayDeque<>();
        // start on the floor under the player
        for (int y = cy; y > cy - 4; y--) if (standable(cx, y, cz)) { q.add(new int[]{cx, y, cz}); ok.add(key(cx, y, cz)); break; }
        while (!q.isEmpty()) {
            int[] c = q.poll();
            int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
            for (int[] d : dirs) {
                int x = c[0] + d[0], z = c[2] + d[1];
                if (Math.abs(x - cx) > r || Math.abs(z - cz) > r) continue;
                // step up one (needs head room above the current spot for the jump), level, or drop
                for (int y = c[1] + 1; y >= c[1] - 24; y--) {
                    if (y == c[1] + 1 && w.playerSolid(c[0], c[1] + 2, c[2])) continue;
                    if (y <= c[1] && (w.playerSolid(x, y + 1, z) || w.playerSolid(x, y + 2, z) && y < c[1])) {
                        if (y < c[1]) break;   // blocked on the way down
                    }
                    if (standable(x, y, z)) {
                        if (ok.add(key(x, y, z))) q.add(new int[]{x, y, z});
                        break;
                    }
                    if (w.playerSolid(x, y, z)) break;   // hit something not standable
                }
            }
        }
        out.removeIf(st -> !ok.contains(key((int) Math.floor(st.feet.x()), (int) Math.floor(st.feet.y() + 0.01), (int) Math.floor(st.feet.z()))));
    }

    private boolean standable(int x, int y, int z) {
        return w.playerSolid(x, y - 1, z) && !w.playerSolid(x, y, z) && !w.playerSolid(x, y + 1, z);
    }

    private static long key(int x, int y, int z) {
        return (((long) x & 0x1FFFFF) << 42) | (((long) y & 0x1FFFFF) << 21) | ((long) z & 0x1FFFFF);
    }

    // ---- aiming ----

    private Physics.Result sim(V3 eye, Calibration.Model m, double yaw, double pitch) {
        V3 look = V3.look(yaw, pitch);
        return Physics.simulate(eye.add(V3.of(m.off)), m.velocity(look, V3.ZERO), p.type, col);
    }

    /** Landing error: horizontal distance, plus a penalty for landing on another level. */
    private double cost(Physics.Result r) {
        V3 e = r.end, t = p.target;
        double h = Math.hypot(e.x() - t.x(), e.z() - t.z());
        return h + 2 * Math.max(0, Math.abs(e.y() - t.y()) - 0.6);
    }

    private Solution solveAt(Stand s, boolean crouch, Calibration.Model m) {
        V3 eye = s.feet.add(new V3(0, crouch ? p.eyeCrouch : p.eyeStand, 0));
        V3 to = p.target.sub(eye);
        double yaw0 = new V3(to.x(), 0, to.z()).yaw();
        // coarse pitch scan on the bearing, then refine every local minimum
        int n = 0;
        double[] pitches = new double[80];
        double[] costs = new double[80];
        for (double pitch = -85; pitch <= 55 && n < 80; pitch += 2, n++) {
            pitches[n] = pitch;
            costs[n] = cost(sim(eye, m, yaw0, pitch));
        }
        Solution best = null;
        for (int i = 0; i < n; i++) {
            boolean min = (i == 0 || costs[i] <= costs[i - 1]) && (i == n - 1 || costs[i] <= costs[i + 1]);
            if (!min || costs[i] > 6) continue;
            double[] a = refine(eye, m, yaw0, pitches[i]);
            Physics.Result r = sim(eye, m, a[0], a[1]);
            double c = cost(r);
            if (c > p.tolerance) continue;
            Solution sol = new Solution();
            sol.feet = s.feet; sol.eye = eye; sol.crouch = crouch; sol.corner = s.corner; sol.model = m;
            sol.yaw = (float) a[0]; sol.pitch = (float) a[1]; sol.result = r; sol.error = c;
            sol.spread = spread(sol);
            sol.score = score(sol);
            if (best == null || sol.score < best.score) best = sol;
        }
        return best;
    }

    /** Pattern search on (yaw, pitch) with shrinking steps. */
    private double[] refine(V3 eye, Calibration.Model m, double yaw, double pitch) {
        double c = cost(sim(eye, m, yaw, pitch));
        for (double step = 1.0; step >= 0.02; step /= 2) {
            boolean moved = true;
            for (int it = 0; moved && it < 12; it++) {
                moved = false;
                double[][] tries = {{yaw + step, pitch}, {yaw - step, pitch}, {yaw, pitch + step}, {yaw, pitch - step}};
                for (double[] t : tries) {
                    double ct = cost(sim(eye, m, t[0], t[1]));
                    if (ct < c - 1e-4) { c = ct; yaw = t[0]; pitch = t[1]; moved = true; }
                }
            }
            if (c < 0.05) break;
        }
        return new double[]{yaw, pitch};
    }

    /** How far the landing moves when the aim is 0.25 deg off or (not in a corner) the feet 0.12 off. */
    private double spread(Solution s) {
        V3 e = s.result.end;
        double worst = 0;
        double[][] aim = {{0.25, 0}, {-0.25, 0}, {0, 0.25}, {0, -0.25}};
        for (double[] d : aim) worst = Math.max(worst, sim(s.eye, s.model, s.yaw + d[0], s.pitch + d[1]).end.dist(e));
        if (s.corner == null) {
            double[][] off = {{0.12, 0}, {-0.12, 0}, {0, 0.12}, {0, -0.12}};
            for (double[] d : off) worst = Math.max(worst, sim(s.eye.add(new V3(d[0], 0, d[1])), s.model, s.yaw, s.pitch).end.dist(e));
        }
        return worst;
    }

    // ---- landmarks ----

    /**
     * Landmarks: outer block corners seen within 12 degrees of the aim. For each, the aim is fixed on the corner
     * and the feet are moved inside the stand cell (corner stands stay put) until the landing is within the
     * tolerance again. The best such throw replaces the plain one.
     */
    private record Mark(V3 at, String name) { }

    /** Collects outer block corners seen within 12 degrees of a throw's aim into the shared set. */
    private void collectMarks(Solution s, java.util.Map<Long, Mark> marks) {
        V3 look = V3.look(s.yaw, s.pitch);
        V3 up0 = Math.abs(look.y()) > 0.99 ? new V3(0, 0, 1) : V3.UP;
        V3 right = look.cross(up0).norm(), up = right.cross(look).norm();
        java.util.Set<Long> seen = new java.util.HashSet<>();
        for (double du = -12; du <= 12.001; du += 0.75)
            for (double dv = -12; dv <= 12.001; dv += 0.75) {
                V3 dir = look.add(right.mul(Math.tan(Math.toRadians(du)))).add(up.mul(Math.tan(Math.toRadians(dv)))).norm();
                Physics.Hit h = col.clip(s.eye, s.eye.add(dir.mul(160)));
                if (h == null) continue;
                V3 in = h.pos().sub(h.normal().mul(0.01));
                int bx = (int) Math.floor(in.x()), by = (int) Math.floor(in.y()), bz = (int) Math.floor(in.z());
                if (!seen.add(key(bx, by, bz) * 7 + faceIndex(h.normal()))) continue;
                V3 mid = new V3(bx + 0.5, by + 0.5, bz + 0.5);
                for (V3 vertex : outerCorners(bx, by, bz, h.normal())) {
                    long k = key((int) Math.round(vertex.x() * 2), (int) Math.round(vertex.y() * 2), (int) Math.round(vertex.z() * 2));
                    if (marks.containsKey(k)) continue;
                    V3 corner = vertex.add(mid.sub(vertex).mul(0.05));   // just inside, so the line really hits it
                    if (!sees(s.eye, corner)) continue;
                    marks.putIfAbsent(k, new Mark(corner, w.name(bx, by, bz) + " 的" + cornerWords(corner, bx, by, bz, right, up) + "角"));
                }
            }
    }

    /** From this stand, aim at the landmark; if it lands near, move the feet in the cell until it lands within. */
    private Solution onMark(Stand st, boolean crouch, Calibration.Model m, Mark mk) {
        double eyeH = crouch ? p.eyeCrouch : p.eyeStand;
        V3 eye = st.feet.add(new V3(0, eyeH, 0));
        if (eye.dist(mk.at) > 120 || !sees(eye, mk.at)) return null;
        if (landCost(st.feet.x(), st.feet.y(), st.feet.z(), eyeH, m, mk.at) > 2.5) return null;
        Solution base = new Solution();
        base.feet = st.feet; base.eye = eye; base.crouch = crouch; base.corner = st.corner; base.model = m;
        Solution t = aimAt(base, mk.at);
        if (t == null) return null;
        t.aimPoint = mk.at;
        t.landmark = mk.name;
        return t;
    }

    /** Aim fixed on a point; feet searched inside the cell (±0.3), or fixed in a corner. */
    private Solution aimAt(Solution s, V3 point) {
        double eyeH = s.eye.y() - s.feet.y();
        double fx = s.feet.x(), fz = s.feet.z();
        double c = landCost(fx, s.feet.y(), fz, eyeH, s.model, point);
        if (s.corner == null) {
            double cx = Math.floor(fx) + 0.5, cz = Math.floor(fz) + 0.5;
            for (double step = 0.1; step >= 0.0125; step /= 2) {
                boolean moved = true;
                for (int it = 0; moved && it < 8; it++) {
                    moved = false;
                    double[][] tries = {{fx + step, fz}, {fx - step, fz}, {fx, fz + step}, {fx, fz - step}};
                    for (double[] q : tries) {
                        if (Math.abs(q[0] - cx) > 0.3 || Math.abs(q[1] - cz) > 0.3) continue;
                        double ct = landCost(q[0], s.feet.y(), q[1], eyeH, s.model, point);
                        if (ct < c - 1e-4) { c = ct; fx = q[0]; fz = q[1]; moved = true; }
                    }
                }
            }
        }
        if (c > p.tolerance) return null;
        Solution t = new Solution();
        t.feet = new V3(fx, s.feet.y(), fz); t.eye = t.feet.add(new V3(0, eyeH, 0));
        t.crouch = s.crouch; t.corner = s.corner; t.model = s.model;
        V3 d = point.sub(t.eye).norm();
        t.yaw = (float) d.yaw(); t.pitch = (float) d.pitch();
        t.result = sim(t.eye, t.model, t.yaw, t.pitch); t.error = cost(t.result);
        // the corner must still be what you see from the moved feet
        if (!sees(t.eye, point)) return null;
        t.spread = spread(t);
        return t;
    }

    /** The point is the first thing hit along the line from the eye. */
    private boolean sees(V3 eye, V3 point) {
        V3 d = point.sub(eye).norm();
        Physics.Hit h = col.clip(eye, point.add(d.mul(0.3)));
        return h != null && h.pos().dist(point) < 0.15;
    }

    private double landCost(double fx, double fy, double fz, double eyeH, Calibration.Model m, V3 point) {
        V3 eye = new V3(fx, fy + eyeH, fz);
        V3 d = point.sub(eye).norm();
        return cost(sim(eye, m, d.yaw(), d.pitch()));
    }

    private static int faceIndex(V3 n) {
        return n.x() > 0.5 ? 0 : n.x() < -0.5 ? 1 : n.y() > 0.5 ? 2 : n.y() < -0.5 ? 3 : n.z() > 0.5 ? 4 : 5;
    }

    /** Corners of the hit face that stick out: nothing visible beside them along either face edge, nor in front. */
    private List<V3> outerCorners(int bx, int by, int bz, V3 n) {
        int nx = (int) Math.round(n.x()), ny = (int) Math.round(n.y()), nz = (int) Math.round(n.z());
        // the two in-plane axes of the face
        int[][] axes = nx != 0 ? new int[][]{{0, 1, 0}, {0, 0, 1}} : ny != 0 ? new int[][]{{1, 0, 0}, {0, 0, 1}} : new int[][]{{1, 0, 0}, {0, 1, 0}};
        List<V3> out = new ArrayList<>();
        for (int sa = -1; sa <= 1; sa += 2)
            for (int sb = -1; sb <= 1; sb += 2) {
                int[] a = axes[0], b = axes[1];
                int ax = bx + a[0] * sa, ay = by + a[1] * sa, az = bz + a[2] * sa;
                int cx = bx + b[0] * sb, cy = by + b[1] * sb, cz = bz + b[2] * sb;
                if (w.visual(ax, ay, az) || w.visual(cx, cy, cz)) continue;           // continues along an edge
                if (w.visual(ax + nx, ay + ny, az + nz) || w.visual(cx + nx, cy + ny, cz + nz)) continue;
                if (w.visual(bx + a[0] * sa + b[0] * sb, by + a[1] * sa + b[1] * sb, bz + a[2] * sa + b[2] * sb)) continue;
                // the vertex: block centre plus half a block along n, a and b
                double vx = bx + 0.5 + 0.5 * (nx + a[0] * sa + b[0] * sb);
                double vy = by + 0.5 + 0.5 * (ny + a[1] * sa + b[1] * sb);
                double vz = bz + 0.5 + 0.5 * (nz + a[2] * sa + b[2] * sb);
                out.add(new V3(vx, vy, vz));
            }
        return out;
    }

    private static String cornerWords(V3 corner, int bx, int by, int bz, V3 right, V3 up) {
        V3 d = corner.sub(new V3(bx + 0.5, by + 0.5, bz + 0.5));
        String v = d.dot(up) >= 0 ? "上" : "下";
        String h = d.dot(right) >= 0 ? "右" : "左";
        return h + v;
    }

    // ---- ranking ----

    private static double score(Solution s) {
        return s.error + 1.5 * s.spread + (s.corner == null ? 0.6 : 0) + (s.landmark == null ? 0.5 : 0) + 0.003 * s.result.ticks;
    }

    /** Best first, at most max, stand spots at least 1.5 blocks apart (or the same spot with another aim). */
    private List<Solution> pick(List<Solution> all) {
        for (Solution s : all) s.score = score(s);
        all.sort(Comparator.comparingDouble(s -> s.score));
        List<Solution> out = new ArrayList<>();
        for (Solution s : all) {
            boolean close = false;
            for (Solution o : out)
                if (o.feet.dist(s.feet) < 1.5 && Math.abs(V3.yawDiff(o.yaw, s.yaw)) < 3 && Math.abs(o.pitch - s.pitch) < 3) { close = true; break; }
            if (close) continue;
            out.add(s);
            if (out.size() >= p.max) break;
        }
        return out;
    }
}
