package dev.celineup.mc;

import dev.celineup.core.Calibration;
import dev.celineup.core.Lineup;
import dev.celineup.core.NadeType;
import dev.celineup.core.Physics;
import dev.celineup.core.Store;
import dev.celineup.core.ThrowRecord;
import dev.celineup.core.V3;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Decides what to show each frame, CS2/完美世界 style:
 * landing spots of the held grenade's lineups on the map; look at one to see where to stand for it;
 * stand on a spot to get the aim point, the throw technique and how far off you are.
 */
public final class Guide {
    public static final int GREEN = 0xFF55FF55, YELLOW = 0xFFFFE04A, RED = 0xFFFF5555, WHITE = 0xFFFFFFFF;
    static final double AT_SPOT = 1.2, POS_OK = 0.12, ANG_OK = 0.25, AIM_DIST = 6;

    public static final class Dest {
        public V3 center;
        public NadeType type;
        public final List<Lineup> lineups = new ArrayList<>();
    }

    private final Store store;
    private final MapDetect maps;
    private final Tracker tracker;
    public final Draw draw = new Draw();
    public final List<String> hud = new ArrayList<>();
    public int hudColor = WHITE;
    public Lineup atSpot;
    public Dest focusDest;
    private int cycle;
    private String cycleKey = "";

    public Guide(Store store, MapDetect maps, Tracker tracker) {
        this.store = store; this.maps = maps; this.tracker = tracker;
    }

    public void nextAtSpot() { cycle++; }

    public void build(Minecraft mc, float partial) {
        draw.lines.clear(); draw.circles.clear(); draw.texts.clear(); draw.points.clear();
        hud.clear();
        if (!Gate.allowed(mc)) { lastPred = null; return; } // only in practice rooms
        String cam = CamCtl.hudLine();
        if (cam != null) hud.add(cam);
        hudColor = WHITE;
        atSpot = null;
        focusDest = null;
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        Store.Settings st = store.settings;
        NadeType held = Mc.nadeOf(p.getMainHandItem());
        V3 eye = Mc.v(p.getEyePosition(partial));
        V3 feet = Mc.v(p.getPosition(partial));
        V3 look = V3.look(p.getYRot(), p.getXRot());
        String map = maps.current();

        if (held != null && st.predict) predict(mc, p, held);
        else lastPred = null;

        boolean show = "all".equals(st.show) || ("held".equals(st.show) && held != null);
        ThrowRecord last = tracker.lastOwn();
        if (last != null && System.currentTimeMillis() - last.startMs < 12_000)
            hud.add("§7已记录刚才的" + last.type.zh + "，按 §fK§7 保存为点位");
        String solving = Solve.hudLine();
        if (solving != null) hud.add(solving);
        V3 goal = Solve.target();
        if (goal != null) {
            draw.circles.add(new Draw.Circle(goal, (float) Solve.tolerance(), 0xFFFF55FF, 3f, 0x33FF55FF, true));
            draw.texts.add(new Draw.Text(goal.add(new V3(0, 0.6, 0)), "反推目标", 0xFFFF55FF, 1f, true));
        }
        List<Lineup> solved = Solve.lineups();
        if (!show && solved.isEmpty()) return;
        if (map == null && solved.isEmpty()) {
            if (held != null) hud.add("§e未识别地图：输入 /cel map set <地图名>");
            return;
        }
        List<Lineup> all = new ArrayList<>();
        for (Lineup l : map == null || !show ? List.<Lineup>of() : store.forMap(map)) {
            if (held != null && !l.type.sameFamily(held)) continue;
            if (l.endV().dist(eye) > st.range && l.standV().dist(eye) > st.range) continue;
            all.add(l);
        }
        if (all.isEmpty() && solved.isEmpty()) return;

        // 1) standing on a spot?
        List<Lineup> here = new ArrayList<>();
        List<Lineup> spots = new ArrayList<>(solved);
        spots.addAll(all);
        for (Lineup l : spots) {
            V3 s = l.standV();
            if (Math.hypot(s.x() - feet.x(), s.z() - feet.z()) < AT_SPOT && Math.abs(s.y() - feet.y()) < 1.6) here.add(l);
        }
        if (!here.isEmpty()) {
            here.sort(Comparator.comparingDouble(l -> Math.hypot(l.stand[0] - feet.x(), l.stand[2] - feet.z())));
            // lineups sharing (nearly) the same spot are cycled with the key
            Lineup first = here.get(0);
            List<Lineup> same = here.stream().filter(l -> l.standV().dist(first.standV()) < 0.35).toList();
            String key = first.id + same.size();
            if (!key.equals(cycleKey)) { cycleKey = key; cycle = 0; }
            atSpot = same.get(Math.floorMod(cycle, same.size()));
            drawSolved(solved, atSpot);
            drawAtSpot(p, atSpot, eye, feet, look, same.size());
            return;
        }
        drawSolved(solved, null);

        // 2) destinations; the one under the crosshair is focused
        List<Dest> dests = group(all);
        double bestAng = 1e9;
        for (Dest d : dests) {
            V3 to = d.center.sub(eye);
            double ang = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, to.norm().dot(look)))));
            double tol = Math.max(2.5, Math.toDegrees(Math.atan2(radius(d.type) * 1.2, to.len())));
            if (ang < tol && ang < bestAng) { bestAng = ang; focusDest = d; }
        }
        for (Dest d : dests) drawDest(d, eye, d == focusDest);
        // stand spots close by, faint
        for (Lineup l : all) {
            if (focusDest != null && focusDest.lineups.contains(l)) continue;
            double dist = l.standV().dist(eye);
            if (dist < 14) {
                int a = (int) (200 - dist * 10);
                draw.circle(l.standV().add(new V3(0, 0.03, 0)), 0.3f, Draw.alpha(l.type.color, a), 2f, Draw.alpha(l.type.color, a / 4), false);
                draw.text(l.standV().add(new V3(0, 0.5, 0)), l.type.shortZh + " " + l.name, Draw.alpha(WHITE, a), 0.3f, false);
            }
        }
        if (focusDest != null) {
            hud.add(color(focusDest.type) + focusDest.type.zh + " §f→ " + names(focusDest, 3));
            hud.add("§7" + focusDest.lineups.size() + " 个站位，走到亮起的圈里");
        }
    }

    /** Deep, distinct colours for the solver's results, by rank. */
    private static final int[] SOLVE_COLORS = {0xFFC62828, 0xFF1565C0, 0xFF2E7D32, 0xFF6A1B9A, 0xFFE65100, 0xFF00838F, 0xFFAD1457};

    public static int solveColor(int i) { return SOLVE_COLORS[Math.floorMod(i, SOLVE_COLORS.length)]; }

    /** /cel solve results stay on screen, each in its own colour, until /cel solve clear: stand ring, number, flight. */
    private void drawSolved(List<Lineup> solved, Lineup skip) {
        for (int i = 0; i < solved.size(); i++) {
            Lineup l = solved.get(i);
            if (l == skip) continue;
            int c = solveColor(i);
            V3 st = l.standV().add(new V3(0, 0.03, 0));
            draw.circle(st, 0.32f, c, 3.5f, Draw.alpha(c, 0x90), true);
            draw.line(st, l.eyeV(), Draw.alpha(c, 0xE0), 3f, true);
            draw.text(l.eyeV().add(new V3(0, 0.45, 0)), "#" + (i + 1), 0xFFFFFFFF, 0.5f, true);
            if (l.path != null && l.path.size() > 1) {
                List<V3> pts = new ArrayList<>();
                for (double[] q : l.path) pts.add(V3.of(q));
                draw.polyline(pts, Draw.alpha(c, 0xE0), 3f, true);
            }
            draw.circle(l.endV().add(new V3(0, 0.04, 0)), 0.35f, c, 3f, Draw.alpha(c, 0x70), true);
        }
    }

    /** The main prediction of the last frame, for the debug log. */
    public record Pred(V3 origin, V3 v1, V3 end, int ticks, String model, NadeType type, List<V3> path, List<V3> bounces) { }
    public volatile Pred lastPred;

    private void predict(Minecraft mc, LocalPlayer p, NadeType held) {
        V3 eye = Mc.v(p.getEyePosition());
        V3 look = V3.look(p.getYRot(), p.getXRot());
        V3 pv = Mc.v(p.getDeltaMovement());
        if (p.onGround() && pv.y() < 0) pv = new V3(pv.x(), 0, pv.z());
        List<Calibration.Model> models = store.calib.models();
        Physics.Collider col = Mc.collider(mc.level);
        int i = 0;
        for (Calibration.Model m : models) {
            V3 origin = eye.add(V3.of(m.off));
            V3 v1 = m.velocity(look, pv);
            Physics.Result r = Physics.simulate(origin, v1, held, col);
            if (i == 0) lastPred = new Pred(origin, v1, r.end, r.ticks, m.button, held, List.copyOf(r.points), List.copyOf(r.bounces));
            drawArc(r, held, i == 0, models.size() > 1 ? button(m.button) : null);
            i++;
        }
    }

    /**
     * CS2-style preview, drawn through walls: a bright continuous line, rings at bounces, and at the end a filled circle with a light beam and the flight time.
     */
    private void drawArc(Physics.Result r, NadeType held, boolean main, String label) {
        int line = main ? 0xF0FFFFFF : 0xB0A0E0FF;
        float w = main ? 3.5f : 2f;
        List<V3> pts = r.points.size() > 1 ? r.points.subList(1, r.points.size()) : r.points;
        draw.polyline(pts, line, w, true);
        for (V3 b : r.bounces) draw.circle(b.add(new V3(0, 0.02, 0)), 0.22f, line, 2f, Draw.alpha(held.color, 0x60), true);
        V3 end = r.end.add(new V3(0, 0.03, 0));
        float rad = (float) Math.min(radius(held), main ? 1.0 : 0.7);
        draw.circle(end, rad, Draw.alpha(held.color, 0xFF), main ? 3f : 2f, Draw.alpha(held.color, main ? 0x70 : 0x40), true);
        draw.circle(end, 0.12f, line, 2f, line, true);
        draw.line(end, end.add(new V3(0, main ? 2.2 : 1.4, 0)), Draw.alpha(held.color, main ? 0xD0 : 0x90), main ? 4f : 2.5f, true);
        String t = String.format("%.1fs", r.ticks / 20.0);
        draw.text(end.add(new V3(0, main ? 2.5 : 1.7, 0)), (label == null ? held.shortZh + " " : label + " ") + t, line, 0.4f, true);
    }

    private void drawAtSpot(LocalPlayer p, Lineup l, V3 eye, V3 feet, V3 look, int count) {
        V3 stand = l.standV();
        double off = Math.hypot(stand.x() - feet.x(), stand.z() - feet.z());
        boolean posOk = off < POS_OK;
        V3 want = l.lookV();
        double dYaw = V3.yawDiff(l.yaw, p.getYRot());
        double dPitch = l.pitch - p.getXRot();
        double ang = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, want.dot(look)))));
        boolean angOk = ang < ANG_OK;
        int si = Solve.lineups().indexOf(l);
        int c = si >= 0 ? solveColor(si) : l.type.color;
        // stand marker
        draw.circle(stand.add(new V3(0, 0.03, 0)), 0.22f, posOk ? GREEN : YELLOW, 3f, Draw.alpha(posOk ? GREEN : YELLOW, 0x50), true);
        draw.point(stand.add(new V3(0, 0.03, 0)), posOk ? GREEN : YELLOW, 6f, true);
        // run-up direction for walk/run throws
        if (l.tech.moveDir != null && !"stand".equals(l.tech.move)) {
            V3 md = V3.of(l.tech.moveDir).norm();
            V3 a = stand.sub(md.mul(4)).add(new V3(0, 0.05, 0)), b = stand.add(new V3(0, 0.05, 0));
            draw.line(a, b, YELLOW, 3f, true);
            draw.text(a.add(new V3(0, 0.4, 0)), "从这里" + ("run".equals(l.tech.move) ? "跑" : "走") + "过去", YELLOW, 0.3f, true);
        }
        // aim target, from where the eye is now
        V3 target = eye.add(want.mul(AIM_DIST));
        int tc = angOk ? GREEN : ang < 1 ? YELLOW : RED;
        draw.ring(target, want, 0.12, tc, 2.5f, true);
        draw.ring(target, want, 0.03, tc, 2f, true);
        draw.point(target, tc, 5f, true);
        if (!angOk) draw.text(target.add(new V3(0, 0.3, 0)), "瞄这里", tc, 0.25f, true);
        // where it goes
        if (l.path != null && l.path.size() > 1) {
            List<V3> pts = new ArrayList<>();
            for (double[] q : l.path) pts.add(V3.of(q));
            draw.polyline(pts, Draw.alpha(c, 0xE0), 2.5f, false);
            draw.polyline(pts, Draw.alpha(c, 0x50), 1.5f, true);
        }
        draw.circle(l.endV().add(new V3(0, 0.03, 0)), radius(l.type), Draw.alpha(c, 0xE0), 3f, Draw.alpha(c, 0x40), true);
        draw.text(l.endV().add(new V3(0, 1.0, 0)), l.name, c, textScale(l.endV().dist(eye)), true);

        hud.add(color(l.type) + "§l" + l.type.zh + " · " + l.name + (count > 1 ? "  §7(" + (Math.floorMod(cycle, count) + 1) + "/" + count + "，按 J 切换)" : ""));
        hud.add("§f" + l.tech.describe() + (l.side.isEmpty() ? "" : "  §7" + l.side) + (l.note.isEmpty() ? "" : "  §7" + l.note));
        if (posOk) hud.add("§a位置 ✔");
        else {
            V3 d = stand.sub(feet);
            V3 fwd = new V3(look.x(), 0, look.z()).norm();
            V3 right = new V3(-fwd.z(), 0, fwd.x());
            double f = d.dot(fwd), r = d.dot(right);
            hud.add(String.format("§e位置偏 %.2f 格  %s %.2f  %s %.2f", off, f >= 0 ? "前" : "后", Math.abs(f), r >= 0 ? "右" : "左", Math.abs(r)));
        }
        if (angOk) hud.add("§a角度 ✔");
        else hud.add(String.format("%s角度 %s %.2f°  %s %.2f°", ang < 1 ? "§e" : "§c", dYaw >= 0 ? "→" : "←", Math.abs(dYaw), dPitch >= 0 ? "↓" : "↑", Math.abs(dPitch)));
        if (posOk && angOk) { hud.add("§a§l✔ 对准了，" + throwVerb(l)); hudColor = GREEN; }
    }

    private void drawDest(Dest d, V3 eye, boolean focused) {
        int c = d.type.color;
        double dist = d.center.dist(eye);
        int a = focused ? 0xFF : (int) Math.max(0x60, 0xE0 - dist);
        draw.circle(d.center.add(new V3(0, 0.03, 0)), radius(d.type), Draw.alpha(c, a), focused ? 3.5f : 2f, Draw.alpha(c, focused ? 0x60 : 0x28), focused);
        draw.text(d.center.add(new V3(0, 1.0, 0)), d.type.shortZh + " " + names(d, focused ? 4 : 1), Draw.alpha(focused ? WHITE : c, a), textScale(dist) * (focused ? 1.3f : 1f), true);
        if (!focused) return;
        for (Lineup l : d.lineups) {
            V3 s = l.standV();
            draw.circle(s.add(new V3(0, 0.03, 0)), 0.35f, Draw.alpha(c, 0xFF), 3f, Draw.alpha(c, 0x50), true);
            draw.line(s, s.add(new V3(0, 2.2, 0)), Draw.alpha(c, 0xC0), 3f, true);
            draw.text(s.add(new V3(0, 2.5, 0)), l.name + " · " + l.tech.describe(), Draw.alpha(WHITE, 0xF0), textScale(s.dist(eye)), true);
            if (l.path != null && l.path.size() > 1) {
                List<V3> pts = new ArrayList<>();
                for (double[] q : l.path) pts.add(V3.of(q));
                draw.dashed(pts, Draw.alpha(c, 0x90), 1.5f, true);
            }
        }
    }

    static List<Dest> group(List<Lineup> all) {
        List<Dest> out = new ArrayList<>();
        for (Lineup l : all) {
            Dest hit = null;
            for (Dest d : out) if (d.type.sameFamily(l.type) && d.center.dist(l.endV()) < 2.0) { hit = d; break; }
            if (hit == null) { hit = new Dest(); hit.center = l.endV(); hit.type = l.type; out.add(hit); }
            hit.lineups.add(l);
        }
        return out;
    }

    static String names(Dest d, int max) {
        List<String> n = new ArrayList<>();
        for (Lineup l : d.lineups) if (!n.contains(l.name)) n.add(l.name);
        String s = String.join(" / ", n.subList(0, Math.min(max, n.size())));
        return n.size() > max ? s + " 等" + n.size() + "个" : s;
    }

    public static float radius(NadeType t) {
        return switch (t) {
            case SMOKE -> 2.2f;
            case MOLOTOV, INCENDIARY -> 1.6f;
            case HE -> 1.0f;
            case FLASH -> 0.7f;
            case DECOY -> 0.6f;
        };
    }

    static float textScale(double dist) { return (float) Math.max(0.32, Math.min(4, dist * 0.014)); }

    static String color(NadeType t) {
        return switch (t) {
            case SMOKE -> "§f";
            case FLASH -> "§b";
            case HE -> "§c";
            case MOLOTOV, INCENDIARY -> "§6";
            case DECOY -> "§a";
        };
    }

    static String button(String b) {
        return switch (b) { case "left" -> "左键"; case "right" -> "右键"; case "both" -> "左右键"; default -> ""; };
    }

    static String throwVerb(Lineup l) {
        if (l.tech.jump) return "跳起来扔！";
        if ("run".equals(l.tech.move)) return "跑起来扔！";
        if ("walk".equals(l.tech.move)) return "走着扔！";
        return "扔！";
    }
}
