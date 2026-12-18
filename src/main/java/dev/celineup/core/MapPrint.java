package dev.celineup.core;

import java.util.ArrayList;
import java.util.List;

/**
 * A map's fingerprint: blocks at fixed positions. CounterEmber loads every map at the same coordinates
 * in its pool worlds (ce_pool_N), so a map can be told by what stands where.
 */
public final class MapPrint {
    public String name;
    public List<Object[]> samples = new ArrayList<>(); // [x, y, z, "namespace:block"]

    public interface Probe {
        /** Block id at a position, or null if that chunk is not loaded. */
        String block(int x, int y, int z);
    }

    /** Fraction of loaded samples that match, or -1 if too few are loaded to tell. */
    public double score(Probe p) {
        int seen = 0, ok = 0;
        for (Object[] s : samples) {
            String b = p.block(num(s[0]), num(s[1]), num(s[2]));
            if (b == null) continue;
            seen++;
            if (b.equals(s[3])) ok++;
        }
        return seen < Math.min(8, samples.size()) ? -1 : (double) ok / seen;
    }

    private static int num(Object o) { return o instanceof Number n ? n.intValue() : Integer.parseInt(o.toString()); }
}
