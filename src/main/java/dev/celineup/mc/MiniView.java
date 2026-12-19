package dev.celineup.mc;

import dev.celineup.CeLineup;
import dev.celineup.core.GridWorld;
import dev.celineup.core.NadeType;
import dev.celineup.core.PipRender;
import dev.celineup.core.V3;
import java.util.List;
import net.minecraft.client.Minecraft;

/**
 * The aim window, like CS2's: while aiming a grenade, a small picture of where it will land, seen from just behind
 * the end of the flight, with the effect area and the flight on it. Drawn by ray casting a block snapshot on a
 * background thread (about five pictures a second), so it never touches the game's own rendering.
 */
public final class MiniView {
    private static final int W = PipRender.W, H = PipRender.H;

    private record Job(GridWorld w, List<V3> path, V3 end, double radius, int tint) { }

    private static volatile Job job;            // latest request
    private static volatile int[] frame;        // latest picture
    private static volatile NadeType frameType;
    private static volatile double frameDist, frameTime;
    private static GridWorld snap;
    private static V3 snapAt;
    private static long snapTick, lastJobTick;
    private static Thread worker;
    private static boolean on;

    private MiniView() { }

    public static void tick(Minecraft mc, long tick) {
        Guide.Pred pr = CeLineup.guide.lastPred;
        on = CeLineup.store.settings.miniview && CeLineup.store.settings.predict && Gate.allowed(mc)
            && mc.player != null && mc.level != null && Mc.nadeOf(mc.player.getMainHandItem()) != null && pr != null
            && pr.path() != null && pr.path().size() > 1;
        if (!on) { frame = null; job = null; snap = null; return; }
        V3 end = pr.end();
        // the blocks around the landing: again when it moved far or every two seconds
        if (snap == null || snapAt.dist(end) > 4 || tick - snapTick > 40) {
            int x = (int) Math.floor(end.x()), y = (int) Math.floor(end.y()), z = (int) Math.floor(end.z());
            snap = Snap.box(mc.level, x - 28, y - 10, z - 28, x + 28, y + 22, z + 28);
            snapAt = end;
            snapTick = tick;
        }
        if (tick - lastJobTick < 4) return;
        lastJobTick = tick;
        double radius = pr.type() == null ? 0 : CeLineup.guide.radius(pr.type());
        job = new Job(snap, pr.path(), end, radius, pr.type() == null ? 0xFFFFFF : pr.type().color & 0xFFFFFF);
        frameType = pr.type();
        frameDist = pr.path().get(0).dist(end);
        frameTime = pr.ticks() / 20.0;
        if (worker == null || !worker.isAlive()) {
            worker = new Thread(MiniView::loop, "celineup-aimwindow");
            worker.setDaemon(true);
            worker.setPriority(Thread.MIN_PRIORITY);
            worker.start();
        }
    }

    private static void loop() {
        int[] buf = new int[W * H];
        Job done = null;
        while (true) {
            Job j = job;
            if (j == null || j == done) {
                try { Thread.sleep(40); } catch (InterruptedException e) { return; }
                continue;
            }
            try {
                PipRender.Cam c = PipRender.camera(j.w(), j.path(), j.end());
                PipRender.render(j.w(), c, j.path(), j.end(), j.radius(), j.tint(), buf);
                frame = buf.clone();
            } catch (Throwable t) {
                frame = null;
            }
            done = j;
        }
    }

    public static void draw(Platform.Gfx g) {
        int[] f = frame;
        if (!on || f == null || CamCtl.mode == CamCtl.Mode.NADE) return;
        int x0 = g.width() - W - 8, y0 = Math.max(14, g.height() / 2 - H / 2 - 20);
        NadeType type = frameType;
        int tc = type == null ? 0xFFFFFFFF : 0xFF000000 | (type.color & 0xFFFFFF);
        g.fill(x0 - 2, y0 - 12, x0 + W + 2, y0 + H + 2, 0xA0000000);
        g.fill(x0 - 2, y0 - 12, x0 + W + 2, y0 - 11, tc);
        g.text((type == null ? "" : type.zh + " ") + String.format("落点 · %.0f 格 · %.1fs", frameDist, frameTime), x0, y0 - 10, 0xFFFFFFFF);
        // runs of equal colour per row: one fill each
        for (int y = 0; y < H; y++) {
            int row = y * W, start = 0;
            for (int x = 1; x <= W; x++) {
                if (x < W && f[row + x] == f[row + start]) continue;
                g.fill(x0 + start, y0 + y, x0 + x, y0 + y + 1, f[row + start]);
                start = x;
            }
        }
    }
}
