package dev.celineup.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Files in config/celineup/: lineups.json (the user's lineups), maps.json (map fingerprints the user taught),
 * calibration.json (own throws for the throw model), settings.json.
 * Built-in maps and lineups ship in the jar under /celineup/.
 */
public final class Store {
    public static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public static final class Settings {
        public String show = "held";     // off | held | all
        public boolean predict = true;
        public boolean builtin = true;   // show lineups mined from match recordings
        public double range = 96;
        public String author = "";
    }

    private final Path dir;
    public final List<Lineup> lineups = new ArrayList<>();
    public final List<Lineup> builtin = new ArrayList<>();
    public final List<MapPrint> maps = new ArrayList<>();
    public final List<MapPrint> builtinMaps = new ArrayList<>();
    public Calibration calib = new Calibration();
    public Settings settings = new Settings();

    public Store(Path dir) { this.dir = dir; }

    public Path dir() { return dir; }

    public void load() {
        try { Files.createDirectories(dir); } catch (Exception ignored) { }
        lineups.clear(); maps.clear(); builtin.clear(); builtinMaps.clear();
        List<Lineup> l = read("lineups.json", new TypeToken<List<Lineup>>() { }.getType());
        if (l != null) lineups.addAll(l);
        List<MapPrint> m = read("maps.json", new TypeToken<List<MapPrint>>() { }.getType());
        if (m != null) maps.addAll(m);
        Calibration c = read("calibration.json", Calibration.class);
        if (c != null) calib = c;
        Settings s = read("settings.json", Settings.class);
        if (s != null) settings = s;
        List<Lineup> bl = resource("/celineup/lineups.json", new TypeToken<List<Lineup>>() { }.getType());
        if (bl != null) for (Lineup x : bl) { x.source = "replay"; builtin.add(x); }
        List<MapPrint> bm = resource("/celineup/maps.json", new TypeToken<List<MapPrint>>() { }.getType());
        if (bm != null) builtinMaps.addAll(bm);
        lineups.removeIf(x -> x == null || x.type == null || x.stand == null || x.end == null);
    }

    public void saveLineups() { write("lineups.json", lineups); }
    public void saveMaps() { write("maps.json", maps); }
    public void saveCalib() { write("calibration.json", calib); }
    public void saveSettings() { write("settings.json", settings); }

    public static String newId() { return UUID.randomUUID().toString().substring(0, 8); }

    /** All lineups for a map: the user's own first, then built-in ones unless hidden. */
    public List<Lineup> forMap(String map) {
        List<Lineup> out = new ArrayList<>();
        for (Lineup x : lineups) if (map != null && map.equals(x.map)) out.add(x);
        if (settings.builtin) for (Lineup x : builtin) if (map != null && map.equals(x.map)) out.add(x);
        return out;
    }

    public List<MapPrint> allMaps() {
        List<MapPrint> out = new ArrayList<>(maps);
        for (MapPrint b : builtinMaps) if (out.stream().noneMatch(x -> x.name.equals(b.name))) out.add(b);
        return out;
    }

    public Lineup find(String id) {
        for (Lineup x : lineups) if (x.id.equals(id)) return x;
        for (Lineup x : builtin) if (x.id.equals(id)) return x;
        return null;
    }

    /** Export: a JSON object {"celineup":1,"lineups":[...]} */
    public static String export(List<Lineup> l) {
        JsonObject o = new JsonObject();
        o.addProperty("celineup", 1);
        o.add("lineups", GSON.toJsonTree(l));
        return GSON.toJson(o);
    }

    public static List<Lineup> parseImport(String text) {
        JsonObject o = GSON.fromJson(text.trim(), JsonObject.class);
        if (o == null || !o.has("lineups")) throw new IllegalArgumentException("不是点位数据");
        List<Lineup> l = GSON.fromJson(o.get("lineups"), new TypeToken<List<Lineup>>() { }.getType());
        l.removeIf(x -> x == null || x.type == null || x.stand == null || x.end == null || x.map == null);
        return l;
    }

    private <T> T read(String name, Type t) {
        Path p = dir.resolve(name);
        if (!Files.exists(p)) return null;
        try (Reader r = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
            return GSON.fromJson(r, t);
        } catch (Exception e) {
            try { Files.copy(p, dir.resolve(name + ".broken"), StandardCopyOption.REPLACE_EXISTING); } catch (Exception ignored) { }
            return null;
        }
    }

    private static <T> T resource(String path, Type t) {
        try (InputStream in = Store.class.getResourceAsStream(path)) {
            if (in == null) return null;
            return GSON.fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), t);
        } catch (Exception e) {
            return null;
        }
    }

    private void write(String name, Object o) {
        try {
            Files.createDirectories(dir);
            Path tmp = dir.resolve(name + ".tmp");
            Files.writeString(tmp, GSON.toJson(o), StandardCharsets.UTF_8);
            Files.move(tmp, dir.resolve(name), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception e) {
            System.err.println("[celineup] cannot write " + name + ": " + e);
        }
    }
}
