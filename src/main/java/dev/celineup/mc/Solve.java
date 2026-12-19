package dev.celineup.mc;

import dev.celineup.CeLineup;
import dev.celineup.core.GridWorld;
import dev.celineup.core.Lineup;
import dev.celineup.core.NadeType;
import dev.celineup.core.Physics;
import dev.celineup.core.Solver;
import dev.celineup.core.V3;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;

/**
 * /cel solve: the crosshair marks where the grenade should land; the solver looks around the player for where to
 * stand and how to aim (see core.Solver). Results show like saved lineups until cleared; /cel solve save <n> keeps one.
 */
public final class Solve {
    private static volatile List<Lineup> results = List.of();
    private static volatile String status;
    private static volatile boolean cancel;
    private static Thread worker;
    private static V3 target;
    private static double tolerance;

    private Solve() { }

    public static List<Lineup> lineups() { return results; }
    public static V3 target() { return results.isEmpty() && worker == null ? null : target; }
    public static double tolerance() { return tolerance; }
    public static String hudLine() { return status; }
    public static boolean running() { return worker != null && worker.isAlive(); }

    public static void start(double tol, double radius) {
        Minecraft mc = Minecraft.getInstance();
        var p = mc.player;
        Level level = mc.level;
        if (p == null || level == null) return;
        if (running()) { Mc.msg("§e正在计算上一个，先 /cel solve stop"); return; }
        NadeType type = Mc.nadeOf(p.getMainHandItem());
        if (type == null) { Mc.msg("§e手里拿着要扔的道具，准星对着想让它落下的地方，再输入 /cel solve"); return; }
        // the target: what the crosshair hits, brought down onto the floor under it
        Physics.Collider live = Mc.collider(level);
        V3 eye = Mc.v(p.getEyePosition());
        Physics.Hit h = live.clip(eye, eye.add(V3.look(p.getYRot(), p.getXRot()).mul(200)));
        if (h == null) { Mc.msg("§e准星没有对着方块（200 格内）"); return; }
        V3 t = h.pos().add(h.normal().mul(0.3));
        if (h.normal().y() < 0.5) {
            Physics.Hit f = live.clip(t, t.add(new V3(0, -24, 0)));
            if (f == null) { Mc.msg("§e准星下方找不到地面"); return; }
            t = f.pos();
        }
        t = new V3(t.x(), t.y() + 0.05, t.z());
        V3 feet = Mc.v(p.position());

        long t0 = System.currentTimeMillis();
        GridWorld w = snapshot(level, feet, t, radius);
        long snapMs = System.currentTimeMillis() - t0;

        Solver.Params prm = new Solver.Params();
        prm.target = t; prm.tolerance = tol; prm.center = feet; prm.radius = radius; prm.type = type;
        prm.models = CeLineup.store.calib.models();
        prm.budgetMs = 30_000;
        target = t; tolerance = tol; cancel = false; results = List.of();
        status = "§b反推中…";
        String map = CeLineup.maps.current();
        worker = new Thread(() -> {
            long s0 = System.currentTimeMillis();
            try {
                List<Solver.Solution> sol = Solver.solve(w, prm, new Solver.Progress() {
                    public void update(int done, int total, int found) {
                        status = "§b反推中 " + (100 * done / Math.max(1, total)) + "% §7· 找到 " + found + " 个可行扔法 · /cel solve stop 取消";
                    }
                    public boolean cancelled() { return cancel; }
                });
                if (cancel) { status = null; return; }
                List<Lineup> out = new ArrayList<>();
                for (int i = 0; i < sol.size(); i++) out.add(toLineup(sol.get(i), i + 1, type, map));
                results = out;
                status = null;
                long ms = System.currentTimeMillis() - s0;
                Minecraft.getInstance().execute(() -> report(out, sol, ms, snapMs));
            } catch (Throwable e) {
                status = null;
                Minecraft.getInstance().execute(() -> Mc.msg("§c反推出错：" + e));
            }
        }, "celineup-solver");
        worker.setDaemon(true);
        worker.setPriority(Thread.MIN_PRIORITY);
        worker.start();
        Mc.msg("§7目标点 " + fmt(t) + "，容差 " + tol + " 格，在你周围 " + (int) radius + " 格内找站位…");
    }

    public static void stop() { cancel = true; status = null; }

    public static void clear() { stop(); results = List.of(); target = null; }

    /** Leaving the room or the practice mode drops everything. */
    public static void tick(boolean allowed) {
        if (!allowed && (running() || !results.isEmpty())) clear();
    }

    public static Lineup get(int n) {
        List<Lineup> r = results;
        return n >= 1 && n <= r.size() ? r.get(n - 1) : null;
    }

    private static void report(List<Lineup> out, List<Solver.Solution> sol, long ms, long snapMs) {
        if (out.isEmpty()) {
            Mc.msg("§e没找到能落进 " + tolerance + " 格范围的扔法（" + ms + " ms）。可以放宽容差或扩大范围：/cel solve <容差> <范围>");
            return;
        }
        Mc.msg("§f找到 " + out.size() + " 种扔法（" + (ms + snapMs) + " ms），已经像点位一样显示在世界里，越靠前越不容易扔歪：");
        for (int i = 0; i < out.size(); i++) {
            Solver.Solution s = sol.get(i);
            Mc.msg("§e#" + (i + 1) + " §f" + out.get(i).name + " §7· " + out.get(i).note);
        }
        Mc.msg("§7/cel solve save <编号> 存为点位 · /cel solve clear 清除");
    }

    private static Lineup toLineup(Solver.Solution s, int n, NadeType type, String map) {
        Lineup l = new Lineup();
        l.id = "solve-" + n;
        l.map = map;
        l.type = type;
        l.stand = s.feet.arr();
        l.eye = s.eye.arr();
        l.yaw = s.yaw;
        l.pitch = s.pitch;
        l.tech.crouch = s.crouch;
        l.tech.button = s.model.button;
        l.path = new ArrayList<>();
        for (V3 q : s.result.points) l.path.add(q.arr());
        l.end = s.result.end.arr();
        l.source = "solve";
        l.created = System.currentTimeMillis();
        StringBuilder name = new StringBuilder("反推#" + n);
        if (s.corner != null) name.append(" ").append(s.corner).append("墙角");
        if (s.landmark != null) name.append(" 标志物");
        l.name = name.toString();
        StringBuilder note = new StringBuilder();
        note.append(s.corner != null ? "贴进" + s.corner + "墙角站" : "站在圈里");
        note.append(s.crouch ? "，蹲下" : "，站着");
        if (!s.model.button.isEmpty()) note.append("，").append(switch (s.model.button) { case "left" -> "左键"; case "right" -> "右键"; default -> "左右键"; });
        note.append(s.landmark != null ? "，准星对准 " + s.landmark : "，准星对准引导圈");
        note.append(String.format("。落点偏 %.1f 格，手抖 0.25° 落点变 %.1f 格，%.1f 秒", s.error, s.spread, s.result.ticks / 20.0));
        l.note = note.toString();
        return l;
    }

    /** Copies the blocks around the stand area and the target (plus room for the arcs and the landmarks). */
    private static GridWorld snapshot(Level level, V3 feet, V3 t, double radius) {
        int r = (int) Math.ceil(radius);
        int x0 = (int) Math.floor(Math.min(feet.x() - r, t.x() - 8)) - 24, x1 = (int) Math.floor(Math.max(feet.x() + r, t.x() + 8)) + 24;
        int z0 = (int) Math.floor(Math.min(feet.z() - r, t.z() - 8)) - 24, z1 = (int) Math.floor(Math.max(feet.z() + r, t.z() + 8)) + 24;
        int y0 = (int) Math.floor(Math.min(feet.y(), t.y())) - 16, y1 = (int) Math.floor(Math.max(feet.y(), t.y())) + 40;
        return Snap.box(level, x0, y0, z0, x1, y1, z1);
    }

    private static String fmt(V3 v) { return String.format("%.1f %.1f %.1f", v.x(), v.y(), v.z()); }
}
