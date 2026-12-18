package dev.celineup.core;

/** Small immutable double vector, free of Minecraft types so the core stays version independent. */
public record V3(double x, double y, double z) {
    public static final V3 ZERO = new V3(0, 0, 0);
    public static final V3 UP = new V3(0, 1, 0);

    public V3 add(V3 o) { return new V3(x + o.x, y + o.y, z + o.z); }
    public V3 sub(V3 o) { return new V3(x - o.x, y - o.y, z - o.z); }
    public V3 mul(double s) { return new V3(x * s, y * s, z * s); }
    public V3 mul(V3 o) { return new V3(x * o.x, y * o.y, z * o.z); }
    public double dot(V3 o) { return x * o.x + y * o.y + z * o.z; }
    public double len() { return Math.sqrt(dot(this)); }
    public double hlen() { return Math.sqrt(x * x + z * z); }
    public double dist(V3 o) { return sub(o).len(); }
    public V3 norm() { double l = len(); return l < 1e-12 ? ZERO : mul(1 / l); }
    public V3 cross(V3 o) { return new V3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x); }

    /** Minecraft look vector: yaw 0 = +z, yaw 90 = -x; pitch -90 = up. Degrees. */
    public static V3 look(double yawDeg, double pitchDeg) {
        double y = Math.toRadians(yawDeg), p = Math.toRadians(pitchDeg);
        return new V3(-Math.sin(y) * Math.cos(p), -Math.sin(p), Math.cos(y) * Math.cos(p));
    }

    public double yaw() { return Math.toDegrees(Math.atan2(-x, z)); }
    public double pitch() { double l = len(); return l < 1e-12 ? 0 : -Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, y / l)))); }

    public double[] arr() { return new double[]{x, y, z}; }
    public static V3 of(double[] a) { return a == null || a.length < 3 ? null : new V3(a[0], a[1], a[2]); }

    /** Signed difference a-b of two yaw angles in (-180, 180]. */
    public static double yawDiff(double a, double b) {
        double d = (a - b) % 360;
        if (d > 180) d -= 360;
        if (d <= -180) d += 360;
        return d;
    }
}
