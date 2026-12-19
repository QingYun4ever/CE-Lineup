package dev.celineup.core;

import java.util.List;

/**
 * The aim window's picture: the predicted landing seen from just behind the end of the flight, ray cast over a
 * block snapshot. Blocks in their map colour, shaded by face, with dark block edges and fog; the effect area tinted
 * in the grenade's colour; the flight drawn as dots where it is not hidden.
 */
public final class PipRender {
    public static final int W = 176, H = 99;
    private static final double FOV = Math.toRadians(70);
    private static final int SKY = 0x8FB3E0;

    private PipRender() { }

    public record Cam(V3 pos, V3 fwd, V3 right, V3 up) { }

    /** Camera behind the landing: back along the flight about 5 blocks, raised, kept out of blocks. */
    public static Cam camera(GridWorld w, List<V3> path, V3 end) {
        V3 back = null;
        for (int i = path.size() - 1; i >= 0; i--) {
            if (path.get(i).dist(end) >= 5) { back = path.get(i); break; }
        }
        V3 dir = back == null ? new V3(0, 0, -1) : end.sub(back);
        V3 h = new V3(dir.x(), 0, dir.z());
        if (h.len() < 1e-3) h = new V3(0, 0, -1);
        h = h.norm();
        V3 want = end.sub(h.mul(5)).add(new V3(0, 3.2, 0));
        V3 look = end.add(new V3(0, 0.3, 0));
        // pull in toward the landing if a block is in the way
        Physics.Hit hit = w.clip(look, want);
        V3 pos = hit == null ? want : hit.pos().add(look.sub(hit.pos()).norm().mul(0.35));
        V3 f = look.sub(pos).norm();
        V3 r = f.cross(V3.UP).norm();
        if (r.len() < 0.5) r = new V3(1, 0, 0);
        V3 u = r.cross(f).norm();
        return new Cam(pos, f, r, u);
    }

    /** Renders into argb (W*H). */
    public static void render(GridWorld w, Cam c, List<V3> path, V3 end, double radius, int tint, int[] out) {
        double th = Math.tan(FOV / 2), aspect = (double) W / H;
        double[] depth = new double[W * H];
        double maxD = 64;
        for (int j = 0; j < H; j++)
            for (int i = 0; i < W; i++) {
                double sx = (2 * (i + 0.5) / W - 1) * th * aspect, sy = (1 - 2 * (j + 0.5) / H) * th;
                V3 d = c.fwd().add(c.right().mul(sx)).add(c.up().mul(sy)).norm();
                Physics.Hit h = w.clip(c.pos(), c.pos().add(d.mul(maxD)));
                int idx = j * W + i;
                if (h == null) { depth[idx] = Double.MAX_VALUE; out[idx] = 0xFF000000 | mix(SKY, 0xFFFFFF, Math.max(0, sy) * 0.2); continue; }
                V3 p = h.pos();
                double dist = p.dist(c.pos());
                depth[idx] = dist;
                V3 in = p.sub(h.normal().mul(0.01));
                int bx = (int) Math.floor(in.x()), by = (int) Math.floor(in.y()), bz = (int) Math.floor(in.z());
                int col = w.at(bx, by, bz).color;
                V3 n = h.normal();
                double k = n.y() > 0.5 ? 1.0 : n.y() < -0.5 ? 0.5 : Math.abs(n.x()) > 0.5 ? 0.8 : 0.68;
                // dark edges: near two block boundaries on the face
                double fx = frac(p.x()), fy = frac(p.y()), fz = frac(p.z());
                double e = 0.05 + 0.004 * dist;
                int near = 0;
                if (Math.abs(n.x()) < 0.5 && (fx < e || fx > 1 - e)) near++;
                if (Math.abs(n.y()) < 0.5 && (fy < e || fy > 1 - e)) near++;
                if (Math.abs(n.z()) < 0.5 && (fz < e || fz > 1 - e)) near++;
                if (near > 0) k *= 0.72;
                int rgb = scale(col, k);
                // effect area
                if (radius > 0) {
                    double hd = Math.hypot(p.x() - end.x(), p.z() - end.z());
                    if (hd < radius && Math.abs(p.y() - end.y()) < 3) rgb = mix(rgb, tint, hd > radius - 0.25 ? 0.75 : 0.38);
                }
                rgb = mix(rgb, SKY, Math.min(0.7, Math.max(0, (dist - 24) / 48)));
                out[idx] = 0xFF000000 | rgb;
            }
        // the flight as a line, where it is not hidden
        for (int k = 1; k < path.size(); k++) {
            V3 a = path.get(k - 1), b = path.get(k);
            int[] sa = project(c, a, th, aspect), sb = project(c, b, th, aspect);
            int steps = sa == null || sb == null ? 24 : Math.max(1, Math.max(Math.abs(sb[0] - sa[0]), Math.abs(sb[1] - sa[1])) * 2);
            for (int q = 0; q <= steps; q++) {
                V3 m = a.add(b.sub(a).mul((double) q / steps));
                int[] s = project(c, m, th, aspect);
                if (s == null) continue;
                double dq = m.dist(c.pos());
                for (int y = s[1]; y <= s[1] + 1; y++)
                    for (int x = s[0]; x <= s[0] + 1; x++) {
                        if (x < 0 || y < 0 || x >= W || y >= H) continue;
                        int idx = y * W + x;
                        if (depth[idx] + 0.2 < dq) continue;
                        out[idx] = 0xFFFFFFFF;
                    }
            }
        }
        // landing marker
        int[] s = project(c, end, th, aspect);
        if (s != null)
            for (int y = -2; y <= 2; y++)
                for (int x = -2; x <= 2; x++) {
                    int px = s[0] + x, py = s[1] + y;
                    if (px < 0 || py < 0 || px >= W || py >= H) continue;
                    boolean ring = Math.abs(x) == 2 || Math.abs(y) == 2;
                    out[py * W + px] = ring ? 0xFF000000 : 0xFFFFFFFF;
                }
    }

    private static int[] project(Cam c, V3 q, double th, double aspect) {
        V3 d = q.sub(c.pos());
        double z = d.dot(c.fwd());
        if (z < 0.1) return null;
        double sx = d.dot(c.right()) / z / (th * aspect), sy = d.dot(c.up()) / z / th;
        int x = (int) Math.floor((sx + 1) / 2 * W), y = (int) Math.floor((1 - sy) / 2 * H);
        return new int[]{x, y};
    }

    private static double frac(double v) { return v - Math.floor(v); }

    private static int scale(int rgb, double k) {
        int r = (int) Math.min(255, ((rgb >> 16) & 255) * k), g = (int) Math.min(255, ((rgb >> 8) & 255) * k), b = (int) Math.min(255, (rgb & 255) * k);
        return (r << 16) | (g << 8) | b;
    }

    private static int mix(int a, int b, double t) {
        int r = (int) (((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = (int) (((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return (r << 16) | (g << 8) | bl;
    }
}
