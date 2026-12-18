package dev.celineup.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Throw model v1 = A*look + B*up + Kh*(player velocity xz) + Ky*(player velocity y), origin = eye + offset.
 * Defaults come from standing throws in match recordings; own throws refine it (ridge regression toward the defaults).
 */
public final class Calibration {
    public static final double A0 = 1.867, B0 = 0.176, KH0 = 0.90, KY0 = 1.0;

    public static final class Sample {
        public double[] look, pv, v1, off;
        public String button = "";
        public boolean onGround;
    }

    public static final class Model {
        public double a = A0, b = B0, kh = KH0, ky = KY0;
        public double[] off = {0, 0, 0};
        public int n;
        public String button = "";

        public V3 velocity(V3 look, V3 pv) {
            return look.mul(a).add(V3.UP.mul(b)).add(new V3(pv.x() * kh, pv.y() * ky, pv.z() * kh));
        }
    }

    public final List<Sample> samples = new ArrayList<>();
    private transient List<Model> models;

    public void add(Sample s) {
        samples.add(s);
        while (samples.size() > 300) samples.remove(0);
        models = null;
    }

    /** One model per throw button seen at least 3 times; "" (all throws) is always present and first. */
    public List<Model> models() {
        if (models != null) return models;
        List<Model> out = new ArrayList<>();
        out.add(fit(samples, ""));
        for (String b : new String[]{"left", "right", "both"}) {
            List<Sample> s = samples.stream().filter(x -> b.equals(x.button)).toList();
            if (s.size() >= 3 && s.size() < samples.size()) out.add(fit(s, b));
        }
        if (out.size() > 1 && out.get(0).n == samples.size()) {
            // several buttons: the catch-all model mixes them, keep only the per-button ones
            boolean mixed = samples.stream().map(x -> x.button).distinct().count() > 1;
            if (mixed) out.remove(0);
        }
        return models = out;
    }

    public Model primary() { return models().get(0); }

    static Model fit(List<Sample> s, String button) {
        Model m = new Model();
        m.button = button;
        m.n = s.size();
        if (s.isEmpty()) return m;
        // unknowns: a, b, kh, ky ; ridge toward defaults with weight lambda
        double lambda = 0.5;
        double[][] ata = new double[4][4];
        double[] atb = new double[4];
        double[] prior = {A0, B0, KH0, KY0};
        for (int i = 0; i < 4; i++) { ata[i][i] += lambda; atb[i] += lambda * prior[i]; }
        double ox = 0, oy = 0, oz = 0;
        for (Sample x : s) {
            for (int k = 0; k < 3; k++) {
                double[] row = {x.look[k], k == 1 ? 1 : 0, k == 1 ? 0 : x.pv[k], k == 1 ? x.pv[k] : 0};
                for (int i = 0; i < 4; i++) {
                    atb[i] += row[i] * x.v1[k];
                    for (int j = 0; j < 4; j++) ata[i][j] += row[i] * row[j];
                }
            }
            if (x.off != null) { ox += x.off[0]; oy += x.off[1]; oz += x.off[2]; }
        }
        double[] th = solve(ata, atb);
        if (th != null) { m.a = th[0]; m.b = th[1]; m.kh = th[2]; m.ky = th[3]; }
        m.off = new double[]{ox / s.size(), oy / s.size(), oz / s.size()};
        return m;
    }

    static double[] solve(double[][] a, double[] b) {
        int n = b.length;
        double[][] m = new double[n][n + 1];
        for (int i = 0; i < n; i++) { System.arraycopy(a[i], 0, m[i], 0, n); m[i][n] = b[i]; }
        for (int c = 0; c < n; c++) {
            int p = c;
            for (int r = c + 1; r < n; r++) if (Math.abs(m[r][c]) > Math.abs(m[p][c])) p = r;
            if (Math.abs(m[p][c]) < 1e-12) return null;
            double[] t = m[c]; m[c] = m[p]; m[p] = t;
            for (int r = 0; r < n; r++) {
                if (r == c) continue;
                double f = m[r][c] / m[c][c];
                for (int k = c; k <= n; k++) m[r][k] -= f * m[c][k];
            }
        }
        double[] x = new double[n];
        for (int i = 0; i < n; i++) x[i] = m[i][n] / m[i][i];
        return x;
    }
}
