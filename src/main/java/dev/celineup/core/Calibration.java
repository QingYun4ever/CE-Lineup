package dev.celineup.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Throw model v1 = A*base(look) + B*up + Kh*(player velocity xz) + Ky*(player velocity y), origin = eye + offset.
 * base() is the full throw fitted from 238 standing throws in match recordings (median error 1.1%): the throw
 * direction is raised by RAISE*(1-|angle|/90deg) and the speed falls the higher you aim. Own throws refine A, B, Kh
 * and Ky per button (ridge regression toward the defaults), so weaker throws (another button) get a smaller A.
 */
public final class Calibration {
    public static final double A0 = 1.0, B0 = 0.0, KH0 = 0.90, KY0 = 1.0;
    static final double SPEED = 1.9251, SPEED_UP = -0.0815, RAISE = Math.toRadians(6.15);

    /** Full-throw velocity for a look direction, standing still. */
    public static V3 base(V3 look) {
        double h = Math.hypot(look.x(), look.z());
        double up = Math.atan2(look.y(), h);
        double a = up + RAISE * (1 - Math.abs(up) / (Math.PI / 2));
        double speed = SPEED + SPEED_UP * Math.sin(up);
        double hx = h < 1e-9 ? 0 : look.x() / h, hz = h < 1e-9 ? 0 : look.z() / h;
        return new V3(hx * Math.cos(a) * speed, Math.sin(a) * speed, hz * Math.cos(a) * speed);
    }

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
            return base(look).mul(a).add(V3.UP.mul(b)).add(new V3(pv.x() * kh, pv.y() * ky, pv.z() * kh));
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
            V3 bv = base(V3.of(x.look));
            double[] bk = {bv.x(), bv.y(), bv.z()};
            for (int k = 0; k < 3; k++) {
                double[] row = {bk[k], k == 1 ? 1 : 0, k == 1 ? 0 : x.pv[k], k == 1 ? x.pv[k] : 0};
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
