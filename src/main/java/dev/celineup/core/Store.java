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
        public boolean debug = false;
        public boolean miniview = true;  // small top-down / side window while aiming    // debug log (config/celineup/debug/)
        public boolean builtin = true;   // show lineups mined from match recordings
        public double range = 96;
        public String author = "";
        public List<String> hiddenBuiltin = new ArrayList<>();  // ids of built-in lineups the user hid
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
    /** Lineups shown in game on this map: hidden ones left out. */
    public List<Lineup> forMap(String map) {
        List<Lineup> out = new ArrayList<>();
        for (Lineup x : lineups) if (map != null && map.equals(x.map) && !x.hidden) out.add(x);
        if (settings.builtin) for (Lineup x : builtin) if (map != null && map.equals(x.map) && !isHidden(x)) out.add(x);
        return out;
    }

    /** Everything for the management screen, hidden ones included; map null = all maps. */
    public List<Lineup> forManage(String map) {
        List<Lineup> out = new ArrayList<>();
        for (Lineup x : lineups) if (map == null || map.equals(x.map)) out.add(x);
        for (Lineup x : builtin) if (map == null || map.equals(x.map)) out.add(x);
        return out;
    }

    /** Map names that have lineups, sorted. */
    public List<String> lineupMaps() {
        java.util.TreeSet<String> s = new java.util.TreeSet<>();
        for (Lineup x : lineups) if (x.map != null) s.add(x.map);
        for (Lineup x : builtin) if (x.map != null) s.add(x.map);
        return new ArrayList<>(s);
    }

    public boolean isBuiltin(Lineup l) { return builtin.contains(l); }

    public boolean isHidden(Lineup l) { return isBuiltin(l) ? settings.hiddenBuiltin.contains(l.id) : l.hidden; }

    public void setHidden(Lineup l, boolean h) {
        if (isBuiltin(l)) {
            settings.hiddenBuiltin.remove(l.id);
            if (h) settings.hiddenBuiltin.add(l.id);
            saveSettings();
        } else {
            l.hidden = h;
            saveLineups();
        }
    }

    /** Deletes one of the user's own lineups (built-in ones can only be hidden). */
    public boolean delete(Lineup l) {
        if (!lineups.remove(l)) return false;
        saveLineups();
        return true;
    }

    /** Adds imported lineups, skipping ones already there (same map, type, spot and angle). Returns {added, duplicates}. */
    public int[] merge(List<Lineup> in) {
        int added = 0, same = 0;
        for (Lineup l : in) {
            boolean dup = lineups.stream().anyMatch(x -> l.map.equals(x.map) && x.type == l.type
                && x.standV().dist(l.standV()) < 0.05 && Math.abs(x.yaw - l.yaw) < 0.05 && Math.abs(x.pitch - l.pitch) < 0.05);
            if (dup) { same++; continue; }
            if (l.id == null || find(l.id) != null) l.id = newId();
            if (l.source == null || l.source.equals("own")) l.source = "import";
            l.hidden = false;
            lineups.add(l);
            added++;
        }
        if (added > 0) saveLineups();
        return new int[] { added, same };
    }

    /** Writes an export file under export/ and returns it. */
    public Path exportFile(String label, List<Lineup> l) throws java.io.IOException {
        Path d = dir.resolve("export");
        Files.createDirectories(d);
        String safe = label.replaceAll("[^A-Za-z0-9_.-]", "_");
        Path f = d.resolve(safe + "-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss").format(new java.util.Date()) + ".json");
        Files.writeString(f, export(l));
        return f;
    }

    /** Imports every .json in import/ and renames each to .json.done. Returns {files, added, duplicates, bad files}. */
    public int[] importFolder() throws java.io.IOException {
        Path d = dir.resolve("import");
        Files.createDirectories(d);
        int files = 0, added = 0, same = 0, bad = 0;
        try (var s = Files.list(d)) {
            for (Path f : s.filter(x -> x.getFileName().toString().toLowerCase().endsWith(".json")).sorted().toList()) {
                try {
                    int[] r = merge(parseImport(Files.readString(f)));
                    added += r[0]; same += r[1]; files++;
                    Files.move(f, f.resolveSibling(f.getFileName() + ".done"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } catch (Exception e) { bad++; }
            }
        }
        return new int[] { files, added, same, bad };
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
