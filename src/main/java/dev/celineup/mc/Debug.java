package dev.celineup.mc;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.celineup.CeLineup;
import dev.celineup.core.Calibration;
import dev.celineup.core.NadeType;
import dev.celineup.core.Physics;
import dev.celineup.core.PlayerSnap;
import dev.celineup.core.ThrowRecord;
import dev.celineup.core.V3;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
//#if MC >= 26.3
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
//#else
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
//#endif
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Debug log (/cel debug on): exact player state, the packets we send, every grenade position packet, and for each
 * own throw the prediction from the release state next to what really happened. One JSON object per line in
 * config/celineup/debug/. Only in practice rooms, like everything else.
 */
public final class Debug {
    private static final Gson GSON = new Gson();
    private static BufferedWriter out;
    private static Path file;
    private static long lines;
    private static long activeUntil;   // keep logging player state for a while after a throw
    private static long tick;

    private Debug() { }

    public static boolean on() { return CeLineup.store != null && CeLineup.store.settings.debug; }

    public static boolean active() { return on() && Gate.allowed(); }

    public static Path file() { return file; }

    public static long lines() { return lines; }

    public static void set(boolean v) {
        CeLineup.store.settings.debug = v;
        CeLineup.store.saveSettings();
        if (!v) close();
    }

    public static void close() {
        try { if (out != null) { write(obj("e", "stop")); out.close(); } } catch (Exception ignored) { }
        out = null;
    }

    // --- JSON helpers ---
    static JsonElement j(Object v) {
        if (v == null) return com.google.gson.JsonNull.INSTANCE;
        if (v instanceof JsonElement e) return e;
        if (v instanceof Boolean b) return new JsonPrimitive(b);
        if (v instanceof Float f) return new JsonPrimitive(f);
        if (v instanceof Double d) return new JsonPrimitive(Double.isFinite(d) ? d : 0);
        if (v instanceof Number n) return new JsonPrimitive(n);
        if (v instanceof V3 p) { JsonArray a = new JsonArray(); a.add(p.x()); a.add(p.y()); a.add(p.z()); return a; }
        if (v instanceof double[] d) { JsonArray a = new JsonArray(); for (double x : d) a.add(x); return a; }
        if (v instanceof float[] d) { JsonArray a = new JsonArray(); for (float x : d) a.add(x); return a; }
        if (v instanceof Collection<?> c) { JsonArray a = new JsonArray(); for (Object x : c) a.add(j(x)); return a; }
        return new JsonPrimitive(String.valueOf(v));
    }

    static JsonObject obj(Object... kv) {
        JsonObject o = new JsonObject();
        for (int i = 0; i + 1 < kv.length; i += 2) if (kv[i + 1] != null) o.add((String) kv[i], j(kv[i + 1]));
        return o;
    }

    public static void log(String event, Object... kv) {
        if (!active()) return;
        JsonObject o = obj(kv);
        o.addProperty("e", event);
        write(o);
    }

    private static void write(JsonObject o) {
        try {
            if (out == null) open();
            o.addProperty("t", System.currentTimeMillis());
            o.addProperty("tick", tick);
            out.write(GSON.toJson(o));
            out.newLine();
            lines++;
        } catch (Exception e) {
            close();
        }
    }

    private static void open() throws Exception {
        Path d = CeLineup.store.dir().resolve("debug");
        Files.createDirectories(d);
        file = d.resolve("debug-" + new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date()) + ".jsonl");
        out = Files.newBufferedWriter(file, StandardCharsets.UTF_8);
        lines = 0;
        var calib = CeLineup.store.calib;
        JsonArray models = new JsonArray();
        for (Calibration.Model m : calib.models())
            models.add(obj("button", m.button, "a", m.a, "b", m.b, "kh", m.kh, "ky", m.ky, "off", m.off, "n", m.n));
        Minecraft mc = Minecraft.getInstance();
        write(obj("e", "start",
            "mod", version("celineup"), "minecraft", version("minecraft"), "fabric_api", version("fabric-api"),
            "server", mc.getCurrentServer() == null ? "singleplayer" : "server",
            "level", Mc.levelKey(mc.level), "map", CeLineup.maps.current(),
            "physics", obj("drag", Physics.DRAG, "gravity", Physics.GRAVITY, "bounceT", Physics.BOUNCE_T,
                "bounceFloor", Physics.BOUNCE_FLOOR, "bounceWall", Physics.BOUNCE_WALL, "friction", Physics.GROUND_FRICTION,
                "stop", Physics.STOP_SPEED, "groundVy", Physics.GROUND_VY, "fuse", Physics.FUSE_TICKS),
            "calibSamples", calib.samples.size(), "models", models));
    }

    private static String version(String id) {
        return FabricLoader.getInstance().getModContainer(id).map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("?");
    }

    // --- hooks ---

    /** End of every client tick (practice only): the player's exact state while a grenade is held or just thrown. */
    public static void tick(Minecraft mc) {
        tick++;
        if (!active()) return;
        LocalPlayer p = mc.player;
        if (p == null) return;
        NadeType held = Mc.nadeOf(p.getMainHandItem());
        long now = System.currentTimeMillis();
        if (held != null && (mc.options.keyAttack.isDown() || mc.options.keyUse.isDown())) activeUntil = now + 4000;
        if (held == null && now > activeUntil) return;
        var o = mc.options;
        String keys = (o.keyUp.isDown() ? "W" : "") + (o.keyLeft.isDown() ? "A" : "") + (o.keyDown.isDown() ? "S" : "")
            + (o.keyRight.isDown() ? "D" : "") + (o.keyJump.isDown() ? "J" : "") + (o.keyShift.isDown() ? "C" : "")
            + (o.keySprint.isDown() ? "R" : "") + (o.keyAttack.isDown() ? "L" : "") + (o.keyUse.isDown() ? "U" : "");
        Guide.Pred pr = CeLineup.guide.lastPred;
        log("p", "pos", Mc.v(p.position()), "eyeH", p.getEyeHeight(), "yaw", p.getYRot(), "pitch", p.getXRot(),
            "vel", Mc.v(p.getDeltaMovement()), "ground", p.onGround(), "crouch", p.isShiftKeyDown(), "sprint", p.isSprinting(),
            "keys", keys, "held", held == null ? null : held.name(),
            "pred", pr == null ? null : obj("origin", pr.origin(), "v1", pr.v1(), "end", pr.end(), "ticks", pr.ticks(), "model", pr.model()));
    }

    /** Every packet we send (practice only). */
    public static void onSend(Packet<?> p) {
        if (!on() || !active()) return;
        if (p instanceof ServerboundMovePlayerPacket m) {
            log("out", "k", "move", "pos", m.hasPosition() ? new double[]{m.getX(0), m.getY(0), m.getZ(0)} : null,
                "rot", m.hasRotation() ? new float[]{m.getYRot(0), m.getXRot(0)} : null, "ground", m.isOnGround());
        //#if MC >= 26.3
        } else if (p instanceof ServerboundPunchPacket) {
            log("out", "k", "swing");
        //#else
        } else if (p instanceof ServerboundSwingPacket) {
            log("out", "k", "swing");
        //#endif
        } else if (p instanceof ServerboundUseItemPacket u) {
            //#if MC >= 26.3
            log("out", "k", "use_item", "seq", u.sequence(), "rot", new float[]{u.yRot(), u.xRot()});
            //#else
            log("out", "k", "use_item", "seq", u.getSequence(), "rot", new float[]{u.getYRot(), u.getXRot()});
            //#endif
        } else if (p instanceof ServerboundPlayerActionPacket a) {
            log("out", "k", "action", "action", a.getAction().name());
        } else if (p instanceof ServerboundPlayerInputPacket i) {
            log("out", "k", "input", "input", i.input().toString());
        } else if (p instanceof ServerboundSetCarriedItemPacket c) {
            log("out", "k", "slot", "slot", c.getSlot());
        }
    }

    /** A grenade-candidate entity appeared. */
    public static void spawn(int id, V3 pos) { log("nade_add", "id", id, "pos", pos); }

    /** A position packet for a tracked entity: kind = sync | teleport | move. */
    public static void move(int id, String kind, V3 pos, NadeType type) {
        log("nade_pos", "id", id, "kind", kind, "pos", pos, "type", type == null ? null : type.name());
    }

    public static void remove(int id) { log("nade_remove", "id", id); }

    public static void mark(String text) {
        if (!on()) return;
        JsonObject o = obj("text", text);
        o.addProperty("e", "mark");
        write(o);
    }

    /** A throw that did not match our own eye positions. */
    public static void unmatched(ThrowRecord t, Collection<PlayerSnap> snaps) {
        if (!active()) return;
        double best = 1e9;
        for (PlayerSnap s : snaps) if (t.spawn != null) best = Math.min(best, s.eye().dist(t.spawn));
        log("throw_other", "id", t.entityId, "type", t.type == null ? null : t.type.name(), "spawn", t.spawn,
            "nearestEyeDist", best, "path", t.path);
    }

    /**
     * An own throw finished: rebuild the prediction from the release snapshot (with the model as it was before this
     * throw was added to the calibration) and compare with the real flight.
     */
    public static void throwDone(ThrowRecord t, Calibration cal, Collection<PlayerSnap> snaps) {
        if (!active() || t.snap == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        List<Calibration.Model> models = cal.models();
        Calibration.Model m = models.get(0);
        for (Calibration.Model x : models) if (x.button.equals(t.button)) m = x;
        PlayerSnap s = t.snap;
        V3 pv = s.vel();
        if (s.onGround() && pv.y() < 0) pv = new V3(pv.x(), 0, pv.z());
        V3 origin = s.eye().add(V3.of(m.off));
        V3 pv1 = m.velocity(s.look(), pv);
        Physics.Result r = Physics.simulate(origin, pv1, t.type, Mc.collider(mc.level));

        V3 v1 = t.v1(), aOrigin = t.origin();
        JsonArray hist = new JsonArray();
        for (PlayerSnap x : snaps)
            if (x.tick() > s.tick() - 30 && x.tick() <= s.tick() + 3)
                hist.add(j(new double[]{x.tick(), x.ms(), x.pos().x(), x.pos().y(), x.pos().z(), x.yaw(), x.pitch(),
                    x.vel().x(), x.vel().y(), x.vel().z(), x.onGround() ? 1 : 0, x.attackKey() ? 1 : 0, x.useKey() ? 1 : 0,
                    x.jumpKey() ? 1 : 0, x.crouch() ? 1 : 0, x.held() == null ? 0 : 1}));

        JsonObject err = new JsonObject();
        String chat = null;
        if (v1 != null && t.end != null) {
            double speedErr = (pv1.len() - v1.len()) / v1.len() * 100;
            double ang = Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, pv1.norm().dot(v1.norm())))));
            double pitchErr = pv1.pitch() - v1.pitch(), yawErr = V3.yawDiff(pv1.yaw(), v1.yaw());
            V3 dir = new V3(v1.x(), 0, v1.z()).norm();
            V3 side = new V3(-dir.z(), 0, dir.x());
            V3 d = r.end.sub(t.end);
            double along = d.dot(dir), across = d.dot(side);
            err = obj("speedPct", speedErr, "angleDeg", ang, "pitchDeg", pitchErr, "yawDeg", yawErr,
                "endDist", r.end.dist(t.end), "endAlong", along, "endAcross", across, "endDy", d.y(),
                "originErr", origin.sub(aOrigin), "spawnEyeErr", t.spawn == null ? null : t.spawn.sub(s.eye()),
                "tickErr5", r.points.size() > 5 && t.path.size() > 4 ? r.points.get(5).dist(t.path.get(4)) : null,
                "tickErr10", r.points.size() > 10 && t.path.size() > 9 ? r.points.get(10).dist(t.path.get(9)) : null,
                "ticksPred", r.ticks, "ticksReal", t.path.size());
            chat = String.format("§7[调试] %s%s：落点偏 §f%.2f§7 格（%s %.2f，%s %.2f），初速度 %+.1f%%，方向偏 %.2f°（上下 %+.2f°）",
                t.type.zh, t.button.isEmpty() ? "" : "·" + Guide.button(t.button), r.end.dist(t.end),
                along >= 0 ? "远" : "近", Math.abs(along), across >= 0 ? "右" : "左", Math.abs(across), speedErr, ang, -pitchErr);
        }
        log("throw", "id", t.entityId, "type", t.type.name(), "button", t.button, "map", CeLineup.maps.current(),
            "snap", obj("tick", s.tick(), "ms", s.ms(), "pos", s.pos(), "eye", s.eye(), "yaw", s.yaw(), "pitch", s.pitch(),
                "vel", s.vel(), "ground", s.onGround(), "crouch", s.crouch(), "sprint", s.sprint()),
            "lastGround", t.lastGround == null ? null : t.lastGround.pos(),
            "model", obj("button", m.button, "a", m.a, "b", m.b, "kh", m.kh, "ky", m.ky, "off", m.off, "n", m.n),
            "spawn", t.spawn, "realOrigin", aOrigin, "realV1", v1, "realPath", t.path, "realEnd", t.end,
            "predOrigin", origin, "predV1", pv1, "predPath", r.points, "predBounces", r.bounces, "predEnd", r.end,
            "err", err, "hist", hist);
        if (chat != null) Mc.msg(chat);
        activeUntil = System.currentTimeMillis() + 2000;
    }

    /** Zips the debug logs with the calibration and settings into export/; returns the zip. */
    public static Path pack() throws Exception {
        if (out != null) out.flush();
        Path dir = CeLineup.store.dir();
        Path exp = dir.resolve("export");
        Files.createDirectories(exp);
        Path zip = exp.resolve("celineup-debug-" + new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date()) + ".zip");
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(zip))) {
            Path dd = dir.resolve("debug");
            if (Files.isDirectory(dd)) try (var st = Files.list(dd)) {
                for (Path f : st.filter(x -> x.toString().endsWith(".jsonl")).sorted().toList()) add(z, "debug/" + f.getFileName(), f);
            }
            for (String n : new String[]{"calibration.json", "settings.json", "maps.json"}) {
                Path f = dir.resolve(n);
                if (Files.exists(f)) add(z, n, f);
            }
        }
        return zip;
    }

    private static void add(ZipOutputStream z, String name, Path f) throws Exception {
        z.putNextEntry(new ZipEntry(name));
        Files.copy(f, z);
        z.closeEntry();
    }

    /** Called once a second or so: makes sure everything written so far is on disk. */
    public static void flush() {
        try { if (out != null) out.flush(); } catch (Exception ignored) { }
    }
}
