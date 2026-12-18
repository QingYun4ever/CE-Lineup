package dev.celineup.mc;

import dev.celineup.core.MapPrint;
import dev.celineup.core.Store;
import dev.celineup.core.V3;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Works out which CE map the current world is, from block fingerprints; the user can also set it by hand. */
public final class MapDetect {
    private final Store store;
    private String levelKey = "";
    private String current;
    private boolean manual;
    private long nextCheck;
    private final Map<String, String> manualByLevel = new HashMap<>();
    public Map<String, Double> lastScores = new LinkedHashMap<>();

    public MapDetect(Store store) { this.store = store; }

    public String current() { return current; }
    public boolean isManual() { return manual; }

    public void tick(Level level, long gameTick) {
        String key = Mc.levelKey(level);
        if (!key.equals(levelKey)) {
            levelKey = key;
            current = manualByLevel.get(key);
            manual = current != null;
            nextCheck = 0;
        }
        if (level == null || manual || gameTick < nextCheck) return;
        nextCheck = gameTick + (current == null ? 20 : 200);
        String best = null;
        double bs = 0;
        lastScores = new LinkedHashMap<>();
        for (MapPrint p : store.allMaps()) {
            double s = p.score((x, y, z) -> Mc.blockId(level, x, y, z));
            lastScores.put(p.name, s);
            if (s > bs) { bs = s; best = p.name; }
        }
        if (best != null && bs >= 0.8) current = best;
        else if (current != null && (lastScores.getOrDefault(current, -1.0) >= 0 && lastScores.get(current) < 0.6)) current = null;
    }

    /** Set the map for the current world by hand, and learn its fingerprint from the blocks around the player. */
    public int setManual(Level level, String name, V3 around) {
        manualByLevel.put(levelKey, name);
        current = name;
        manual = true;
        MapPrint p = store.maps.stream().filter(m -> m.name.equals(name)).findFirst().orElse(null);
        if (p == null) { p = new MapPrint(); p.name = name; store.maps.add(p); }
        List<Object[]> fresh = sample(level, around);
        for (Object[] s : fresh) {
            boolean dup = false;
            for (Object[] o : p.samples) if (n(o[0]) == n(s[0]) && n(o[1]) == n(s[1]) && n(o[2]) == n(s[2])) { dup = true; break; }
            if (!dup) p.samples.add(s);
        }
        while (p.samples.size() > 240) p.samples.remove(0);
        store.saveMaps();
        return fresh.size();
    }

    private static int n(Object o) { return ((Number) o).intValue(); }

    public void clearManual() { manualByLevel.remove(levelKey); manual = false; current = null; nextCheck = 0; }

    /** Top solid block of columns on an 8-block grid around the player (up to 81 samples). */
    static List<Object[]> sample(Level level, V3 c) {
        List<Object[]> out = new ArrayList<>();
        int cx = (int) Math.floor(c.x()), cy = (int) Math.floor(c.y()), cz = (int) Math.floor(c.z());
        for (int dx = -32; dx <= 32; dx += 8) {
            for (int dz = -32; dz <= 32; dz += 8) {
                int x = cx + dx, z = cz + dz;
                for (int y = cy + 16; y >= cy - 24; y--) {
                    String b = Mc.blockId(level, x, y, z);
                    if (b == null) break;
                    if (b.endsWith(":air") || b.endsWith("_air") || b.equals("minecraft:barrier") || b.equals("minecraft:light") || b.equals("minecraft:structure_void")) continue;
                    out.add(new Object[]{x, y, z, b});
                    break;
                }
            }
        }
        return out;
    }
}
