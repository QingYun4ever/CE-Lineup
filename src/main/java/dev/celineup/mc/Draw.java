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
    /** A filled quad, corners counter-clockwise as seen from the front. */
    public record Quad(V3 a, V3 b, V3 c, V3 d, int argb, boolean top) { }

    public final List<Line> lines = new ArrayList<>();
    public final List<Circle> circles = new ArrayList<>();
    public final List<Text> texts = new ArrayList<>();
    public final List<Point> points = new ArrayList<>();
    public final List<Quad> quads = new ArrayList<>();

    /**
     * Camera position of this frame. When set, lines are drawn as quads turned to the camera instead of GL lines:
     * shaderpacks may drop line rendering altogether (an option to hide block outlines can kill every line).
     */
    public V3 cam;

    public void clear(V3 cam) {
        lines.clear(); circles.clear(); texts.clear(); points.clear(); quads.clear();
        this.cam = cam;
    }

    public void line(V3 a, V3 b, int argb, float w, boolean top) {
        if (cam != null) ribbon(List.of(a, b), argb, w, top, cam);
        else lines.add(new Line(a, b, argb, w, top));
    }

    public void polyline(List<V3> pts, int argb, float w, boolean top) {
        if (cam != null) { ribbon(pts, argb, w, top, cam); return; }
        for (int i = 1; i < pts.size(); i++) line(pts.get(i - 1), pts.get(i), argb, w, top);
    }

    /**
     * A path as a band of quads turned to the camera, about px pixels wide at any distance. Shaderpacks may drop
     * line rendering altogether (some have an option to hide block outlines that kills every line); quads stay.
     */
    public void ribbon(List<V3> pts, int argb, float px, boolean top, V3 cam) {
        for (int i = 1; i < pts.size(); i++) {
            V3 a = pts.get(i - 1), b = pts.get(i);
            V3 d = b.sub(a);
            if (d.len() < 1e-6) continue;
            V3 ha = side(d, a, cam, px), hb = side(d, b, cam, px);
            if (ha == null || hb == null) continue;
            V3 p0 = a.sub(ha), p1 = b.sub(hb), p2 = b.add(hb), p3 = a.add(ha);
            // counter-clockwise from the camera, so back-face culling keeps it
            V3 n = p1.sub(p0).cross(p2.sub(p0));
            if (n.dot(cam.sub(p0)) < 0) quads.add(new Quad(p0, p3, p2, p1, argb, top));
            else quads.add(new Quad(p0, p1, p2, p3, argb, top));
        }
    }

    private static V3 side(V3 dir, V3 at, V3 cam, float px) {
        V3 to = cam.sub(at);
        double dist = to.len();
        V3 s = dir.cross(to);
        if (s.len() < 1e-9) return null;
        double half = Math.max(0.006, 0.0008 * px * dist);
        return s.norm().mul(half);
    }

    /** Every other segment, for paths that should read as a hint rather than a solid line. */
    public void dashed(List<V3> pts, int argb, float w, boolean top) {
        for (int i = 1; i < pts.size(); i += 2) line(pts.get(i - 1), pts.get(i), argb, w, top);
    }

    public void circle(V3 c, float r, int stroke, float w, int fill, boolean top) {
        if (cam == null || (stroke >>> 24) == 0) { circles.add(new Circle(c, r, stroke, w, fill, top)); return; }
        if ((fill >>> 24) != 0) circles.add(new Circle(c, r, 0, w, fill, top));
        List<V3> ring = new ArrayList<>();
        for (int i = 0; i <= 24; i++) {
            double t = i * Math.PI * 2 / 24;
            ring.add(c.add(new V3(Math.cos(t) * r, 0, Math.sin(t) * r)));
        }
        ribbon(ring, stroke, w, top, cam);
    }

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

    public boolean isEmpty() { return lines.isEmpty() && circles.isEmpty() && texts.isEmpty() && points.isEmpty() && quads.isEmpty(); }
}
