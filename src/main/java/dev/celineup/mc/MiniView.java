package dev.celineup.mc;

import dev.celineup.CeLineup;
import dev.celineup.core.NadeType;
import dev.celineup.core.V3;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.List;

/**
 * The small window next to the crosshair while aiming a grenade, in place of CS2's picture-in-picture: a top-down
 * map around the predicted landing (throw direction up, blocks in their map colour, higher = lighter) with the
 * flight, bounces, effect radius and you on it, and under it a side view of the arc over the ground.
 */
public final class MiniView {
    private static final int N = 33, CELL = 4, SIZE = N * CELL;          // 33x33 blocks, 132 px
    private static final int SIDE_H = 46, SIDE_STEPS = 66;
    private static final int[] grid = new int[N * N];
    private static final double[] ground = new double[SIDE_STEPS + 1];
    private static boolean ready;
    private static V3 center, fwd, right, origin;
    private static double sideLen, sideTop, sideBottom;
    private static long lastTick;

    private MiniView() { }

    /** Re-sample the blocks around the current prediction (every few ticks). */
    public static void tick(Minecraft mc, long tick) {
        Guide.Pred pr = CeLineup.guide.lastPred;
        boolean on = CeLineup.store.settings.miniview && CeLineup.store.settings.predict && Gate.allowed(mc)
            && mc.player != null && Mc.nadeOf(mc.player.getMainHandItem()) != null && pr != null && pr.path() != null;
        if (!on) { ready = false; return; }
        if (ready && tick - lastTick < 4) return;
        lastTick = tick;
        Level level = mc.level;
        center = pr.end();
        origin = pr.path().get(0);
        V3 h = center.sub(origin);
        fwd = new V3(h.x(), 0, h.z()).norm();
        if (fwd.len() < 0.5) fwd = V3.look(mc.player.getYRot(), 0);
        right = new V3(-fwd.z(), 0, fwd.x());
        int floor = (int) Math.floor(center.y() - 0.1);
        for (int j = 0; j < N; j++)
            for (int i = 0; i < N; i++) {
                double u = i - N / 2, v = N / 2 - j;
                V3 w = center.add(right.mul(u)).add(fwd.mul(v));
                grid[j * N + i] = colour(level, (int) Math.floor(w.x()), floor, (int) Math.floor(w.z()));
            }
        // side view: ground height under the line from the throw to the landing
        sideLen = Math.max(1, h.hlen());
        double top = Math.max(origin.y(), center.y());
        for (V3 p : pr.path()) top = Math.max(top, p.y());
        double bottom = Math.min(origin.y(), center.y()) - 3;
        for (int k = 0; k <= SIDE_STEPS; k++) {
            V3 w = origin.add(fwd.mul(sideLen * k / SIDE_STEPS));
            ground[k] = top(level, (int) Math.floor(w.x()), (int) Math.floor(top + 1), (int) Math.floor(bottom), (int) Math.floor(w.z()));
            bottom = Math.min(bottom, ground[k] - 1);
        }
        sideTop = top + 1;
        sideBottom = bottom;
        ready = true;
    }

    private static boolean solid(Level l, BlockPos p) {
        BlockState s = l.getBlockState(p);
        return !s.isAir() && !s.is(Blocks.BARRIER) && !s.getCollisionShape(l, p, CollisionContext.empty()).isEmpty();
    }

    /** Height of the highest solid block at x,z from y0 down to y1 (top surface), or y1. */
    private static double top(Level l, int x, int y0, int y1, int z) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int y = y0; y >= y1; y--) if (solid(l, p.set(x, y, z))) return y + 1;
        return y1;
    }

    private static int colour(Level l, int x, int floor, int z) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int y = floor + 3; y >= floor - 8; y--) {
            if (!solid(l, p.set(x, y, z))) continue;
            int c = l.getBlockState(p).getMapColor(l, p).col;
            if (c == 0) c = 0x808080;
            int dh = y - floor;                          // 0 = same level as the landing
            double k = dh >= 1 ? 1.25 + 0.1 * Math.min(2, dh - 1) : 0.85 + 0.07 * Math.max(-8, dh);
            return 0xFF000000 | shade(c, k);
        }
        return 0xFF101010;
    }

    private static int shade(int rgb, double k) {
        int r = (int) Math.min(255, ((rgb >> 16) & 255) * k), g = (int) Math.min(255, ((rgb >> 8) & 255) * k), b = (int) Math.min(255, (rgb & 255) * k);
        return (r << 16) | (g << 8) | b;
    }

    public static void draw(Platform.Gfx g) {
        if (!ready || CamCtl.mode == CamCtl.Mode.NADE) return;
        Guide.Pred pr = CeLineup.guide.lastPred;
        if (pr == null || pr.path() == null) return;
        int x0 = g.width() - SIZE - 8, y0 = Math.max(4, g.height() / 2 - (SIZE + SIDE_H + 18) / 2);
        // frame and title
        NadeType type = pr.type();
        int tc = type == null ? 0xFFFFFFFF : 0xFF000000 | (type.color & 0xFFFFFF);
        g.fill(x0 - 2, y0 - 12, x0 + SIZE + 2, y0 + SIZE + SIDE_H + 4, 0xA0000000);
        g.fill(x0 - 2, y0 - 12, x0 + SIZE + 2, y0 - 11, tc);
        String title = (type == null ? "" : type.zh + " ") + String.format("%.0f 格 · %.1fs", origin.dist(center), pr.ticks() / 20.0);
        g.text(title, x0, y0 - 10, 0xFFFFFFFF);
        // map
        for (int j = 0; j < N; j++)
            for (int i = 0; i < N; i++) g.fill(x0 + i * CELL, y0 + j * CELL, x0 + i * CELL + CELL, y0 + j * CELL + CELL, grid[j * N + i]);
        int cx = x0 + SIZE / 2 + CELL / 2, cy = y0 + SIZE / 2 + CELL / 2;
        // effect radius
        double rad = Guide.radius(type);
        for (int a = 0; a < 48; a++) {
            double t = a * Math.PI * 2 / 48;
            dot(g, x0, y0, cx + (int) Math.round(Math.cos(t) * rad * CELL), cy + (int) Math.round(Math.sin(t) * rad * CELL), 1, tc);
        }
        // flight
        List<V3> path = pr.path();
        for (int k = 0; k < path.size(); k++) {
            int[] s = screen(path.get(k), cx, cy);
            dot(g, x0, y0, s[0], s[1], k % 5 == 0 ? 2 : 1, k % 5 == 0 ? tc : 0xFFFFFFFF);
        }
        if (pr.bounces() != null) for (V3 b : pr.bounces()) { int[] s = screen(b, cx, cy); dot(g, x0, y0, s[0], s[1], 2, 0xFFFFE060); }
        dot(g, x0, y0, cx, cy, 2, 0xFFFFFFFF);
        // you (at the edge when off the map)
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            int[] s = screen(Mc.v(mc.player.position()), cx, cy);
            int px = Math.max(x0 + 2, Math.min(x0 + SIZE - 3, s[0])), py = Math.max(y0 + 2, Math.min(y0 + SIZE - 3, s[1]));
            g.fill(px - 2, py - 2, px + 3, py + 3, 0xFF000000);
            g.fill(px - 1, py - 1, px + 2, py + 2, 0xFF55FF55);
        }
        // side view
        int sy0 = y0 + SIZE + 4, sh = SIDE_H - 4;
        g.fill(x0, sy0, x0 + SIZE, sy0 + sh, 0xC0101418);
        double span = Math.max(1e-3, sideTop - sideBottom);
        for (int k = 0; k <= SIDE_STEPS; k++) {
            int px = x0 + k * (SIZE - 1) / SIDE_STEPS;
            int py = sy0 + (int) Math.round((sideTop - ground[k]) / span * sh);
            g.fill(px, Math.max(sy0, py), px + 2, sy0 + sh, 0xFF5A5F66);
        }
        for (V3 p : path) {
            double along = p.sub(origin).dot(fwd);
            if (along < -0.5 || along > sideLen + 0.5) continue;
            int px = x0 + (int) Math.round(along / sideLen * (SIZE - 1));
            int py = sy0 + (int) Math.round((sideTop - p.y()) / span * sh);
            if (py >= sy0 && py < sy0 + sh) g.fill(px, py, px + 2, py + 2, 0xFFFFFFFF);
        }
        int ex = x0 + SIZE - 2, ey = sy0 + (int) Math.round((sideTop - center.y()) / span * sh);
        g.fill(ex - 2, Math.max(sy0, ey - 2), ex + 1, Math.min(sy0 + sh, ey + 2), tc);
    }

    private static int[] screen(V3 w, int cx, int cy) {
        V3 d = w.sub(center);
        return new int[]{cx + (int) Math.round(d.dot(right) * CELL), cy - (int) Math.round(d.dot(fwd) * CELL)};
    }

    private static void dot(Platform.Gfx g, int x0, int y0, int x, int y, int r, int c) {
        if (x < x0 || y < y0 || x >= x0 + SIZE || y >= y0 + SIZE) return;
        g.fill(x - r / 2, y - r / 2, x - r / 2 + Math.max(1, r), y - r / 2 + Math.max(1, r), c);
    }
}
