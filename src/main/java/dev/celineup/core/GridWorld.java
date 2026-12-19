package dev.celineup.core;

import java.util.ArrayList;
import java.util.List;

/**
 * A copy of a box of blocks, taken on the client thread and read by the solver on others.
 * Each block is an index into a palette of block kinds (grenade boxes, blocks players, visible, name).
 */
public final class GridWorld implements Solver.World {
    public static final class Kind {
        public final double[][] boxes;   // grenade collision, block-local {x0,y0,z0,x1,y1,z1}; empty for barriers
        public final boolean playerSolid, visual;
        public final String name;
        public int color = 0x808080;     // map colour, for the aim window
        public Kind(double[][] boxes, boolean playerSolid, boolean visual, String name) {
            this.boxes = boxes; this.playerSolid = playerSolid; this.visual = visual; this.name = name;
        }
    }

    public final int ox, oy, oz, sx, sy, sz;
    private final short[] cells;
    private final List<Kind> palette = new ArrayList<>();

    public GridWorld(int ox, int oy, int oz, int sx, int sy, int sz) {
        this.ox = ox; this.oy = oy; this.oz = oz; this.sx = sx; this.sy = sy; this.sz = sz;
        this.cells = new short[sx * sy * sz];
        palette.add(new Kind(new double[0][], false, false, "air"));
    }

    /** Adds a kind and returns its index (0 is air). */
    public int kind(Kind k) {
        palette.add(k);
        if (palette.size() > Short.MAX_VALUE) throw new IllegalStateException("too many block kinds");
        return palette.size() - 1;
    }

    public void set(int x, int y, int z, int kind) {
        int i = index(x, y, z);
        if (i >= 0) cells[i] = (short) kind;
    }

    private int index(int x, int y, int z) {
        x -= ox; y -= oy; z -= oz;
        if (x < 0 || y < 0 || z < 0 || x >= sx || y >= sy || z >= sz) return -1;
        return (y * sz + z) * sx + x;
    }

    public Kind at(int x, int y, int z) {
        int i = index(x, y, z);
        return palette.get(i < 0 ? 0 : cells[i]);
    }

    @Override public boolean playerSolid(int x, int y, int z) { return at(x, y, z).playerSolid; }
    @Override public boolean visual(int x, int y, int z) { return at(x, y, z).visual; }
    @Override public String name(int x, int y, int z) { return at(x, y, z).name; }

    @Override
    public Physics.Collider collider() { return this::clip; }

    /** Walks the cells the segment passes (Amanatides & Woo) and returns the first box it enters. */
    public Physics.Hit clip(V3 from, V3 to) {
        double dx = to.x() - from.x(), dy = to.y() - from.y(), dz = to.z() - from.z();
        int x = (int) Math.floor(from.x()), y = (int) Math.floor(from.y()), z = (int) Math.floor(from.z());
        int ex = (int) Math.floor(to.x()), ey = (int) Math.floor(to.y()), ez = (int) Math.floor(to.z());
        int stx = dx > 0 ? 1 : dx < 0 ? -1 : 0, sty = dy > 0 ? 1 : dy < 0 ? -1 : 0, stz = dz > 0 ? 1 : dz < 0 ? -1 : 0;
        double tdx = stx == 0 ? Double.MAX_VALUE : Math.abs(1 / dx), tdy = sty == 0 ? Double.MAX_VALUE : Math.abs(1 / dy), tdz = stz == 0 ? Double.MAX_VALUE : Math.abs(1 / dz);
        double tmx = stx == 0 ? Double.MAX_VALUE : ((stx > 0 ? x + 1 - from.x() : from.x() - x) * tdx);
        double tmy = sty == 0 ? Double.MAX_VALUE : ((sty > 0 ? y + 1 - from.y() : from.y() - y) * tdy);
        double tmz = stz == 0 ? Double.MAX_VALUE : ((stz > 0 ? z + 1 - from.z() : from.z() - z) * tdz);
        for (int guard = 0; guard < 4096; guard++) {
            Physics.Hit h = hitCell(x, y, z, from, dx, dy, dz);
            if (h != null) return h;
            if (x == ex && y == ey && z == ez) return null;
            if (tmx < tmy && tmx < tmz) { if (tmx > 1) return null; x += stx; tmx += tdx; }
            else if (tmy < tmz) { if (tmy > 1) return null; y += sty; tmy += tdy; }
            else { if (tmz > 1) return null; z += stz; tmz += tdz; }
        }
        return null;
    }

    private Physics.Hit hitCell(int cx, int cy, int cz, V3 o, double dx, double dy, double dz) {
        Kind k = at(cx, cy, cz);
        if (k.boxes.length == 0) return null;
        double best = Double.MAX_VALUE;
        int axis = -1;
        for (double[] b : k.boxes) {
            double[] lo = {cx + b[0], cy + b[1], cz + b[2]}, hi = {cx + b[3], cy + b[4], cz + b[5]};
            double[] org = {o.x(), o.y(), o.z()}, d = {dx, dy, dz};
            double tin = -Double.MAX_VALUE, tout = Double.MAX_VALUE;
            int inAxis = -1;
            boolean miss = false;
            for (int a = 0; a < 3; a++) {
                if (Math.abs(d[a]) < 1e-12) {
                    if (org[a] < lo[a] || org[a] > hi[a]) { miss = true; break; }
                    continue;
                }
                double t1 = (lo[a] - org[a]) / d[a], t2 = (hi[a] - org[a]) / d[a];
                if (t1 > t2) { double t = t1; t1 = t2; t2 = t; }
                if (t1 > tin) { tin = t1; inAxis = a; }
                tout = Math.min(tout, t2);
            }
            if (miss || tin > tout || tin < 0 || tin > 1 || inAxis < 0) continue;   // starting inside: ignored
            if (tin < best) { best = tin; axis = inAxis; }
        }
        if (axis < 0) return null;
        V3 pos = new V3(o.x() + dx * best, o.y() + dy * best, o.z() + dz * best);
        V3 n = axis == 0 ? new V3(-Math.signum(dx), 0, 0) : axis == 1 ? new V3(0, -Math.signum(dy), 0) : new V3(0, 0, -Math.signum(dz));
        return new Physics.Hit(pos, n);
    }
}
