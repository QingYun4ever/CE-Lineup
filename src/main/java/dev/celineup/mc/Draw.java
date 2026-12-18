package dev.celineup.mc;

import dev.celineup.core.V3;

import java.util.ArrayList;
import java.util.List;

/** World-space primitives built by the guide each frame; WorldRender turns them into this version's draw calls. */
public final class Draw {
    public record Line(V3 a, V3 b, int argb, float width, boolean top) { }
    public record Circle(V3 c, float r, int stroke, float width, int fill, boolean top) { }
    public record Text(V3 p, String s, int argb, float scale, boolean top) { }
    public record Point(V3 p, int argb, float size, boolean top) { }

    public final List<Line> lines = new ArrayList<>();
    public final List<Circle> circles = new ArrayList<>();
    public final List<Text> texts = new ArrayList<>();
    public final List<Point> points = new ArrayList<>();

    public void line(V3 a, V3 b, int argb, float w, boolean top) { lines.add(new Line(a, b, argb, w, top)); }

    public void polyline(List<V3> pts, int argb, float w, boolean top) {
        for (int i = 1; i < pts.size(); i++) line(pts.get(i - 1), pts.get(i), argb, w, top);
    }

    /** Every other segment, for paths that should read as a hint rather than a solid line. */
    public void dashed(List<V3> pts, int argb, float w, boolean top) {
        for (int i = 1; i < pts.size(); i += 2) line(pts.get(i - 1), pts.get(i), argb, w, top);
    }

    public void circle(V3 c, float r, int stroke, float w, int fill, boolean top) { circles.add(new Circle(c, r, stroke, w, fill, top)); }

    public void text(V3 p, String s, int argb, float scale, boolean top) { texts.add(new Text(p, s, argb, scale, top)); }

    public void point(V3 p, int argb, float size, boolean top) { points.add(new Point(p, argb, size, top)); }

    /** A ring that faces the viewer (for aim targets): built from line segments. */
    public void ring(V3 c, V3 normal, double r, int argb, float w, boolean top) {
        V3 n = normal.norm();
        V3 a = Math.abs(n.y()) > 0.9 ? new V3(1, 0, 0) : new V3(0, 1, 0);
        V3 u = n.cross(a).norm(), v = n.cross(u).norm();
        V3 prev = null;
        for (int i = 0; i <= 24; i++) {
            double t = i * Math.PI * 2 / 24;
            V3 p = c.add(u.mul(Math.cos(t) * r)).add(v.mul(Math.sin(t) * r));
            if (prev != null) line(prev, p, argb, w, top);
            prev = p;
        }
    }

    public static int alpha(int argb, int a) { return (argb & 0x00FFFFFF) | (Math.max(0, Math.min(255, a)) << 24); }

    public boolean isEmpty() { return lines.isEmpty() && circles.isEmpty() && texts.isEmpty() && points.isEmpty(); }
}
