package dev.ksu.editor.tool;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.util.math.Vec3d;

/** Editable cubic knots. Manual handles are offsets, so translating a knot preserves its tangents. */
public final class BezierPath {
    public static final class Knot {
        public final Vec3d point;
        public final Vec3d in, out;

        public final Integer width, height, depth;

        public Knot(Vec3d point) { this(point, null, null); }
        public Knot(Vec3d point, Vec3d in, Vec3d out) {
            this(point, in, out, null, null, null);
        }
        private Knot(Vec3d point, Vec3d in, Vec3d out, Integer width, Integer height, Integer depth) {
            this.width = width;
            this.height = height;
            this.depth = depth;
            if ((in == null) != (out == null)) throw new IllegalArgumentException("incomplete handles");
            this.point = point;
            this.in = in;
            this.out = out;
        }

        public Knot moved(Vec3d position) { return new Knot(position, in, out, width, height, depth); }

        public Knot section(Integer w, Integer h, Integer d) { return new Knot(point, in, out, w, h, d); }
        public boolean local() { return width != null || height != null || depth != null; }
        public Knot handles(Vec3d i, Vec3d o) { return new Knot(point, i, o, width, height, depth); }

        @Override public boolean equals(Object other) {
            if (!(other instanceof Knot)) return false;
            Knot k = (Knot) other;
            return point.equals(k.point) && Objects.equals(in, k.in) && Objects.equals(out, k.out)
                    && Objects.equals(width,k.width) && Objects.equals(height,k.height) && Objects.equals(depth,k.depth);
        }
        @Override public int hashCode() { return Objects.hash(point, in, out, width, height, depth); }
    }

    public static Vec3d handle(List<Knot> knots, boolean closed, int index, boolean outgoing) {
        Knot k = knots.get(index);
        if (k.in != null) return k.point.add(outgoing ? k.out : k.in);
        int n = knots.size();
        if (n < 2) return k.point;
        Vec3d before = knots.get((index + n - 1) % n).point;
        Vec3d after = knots.get((index + 1) % n).point;
        Vec3d incoming = k.point.subtract(before), forward = after.subtract(k.point);
        if (!closed && index == 0) incoming = forward;
        if (!closed && index == n - 1) forward = incoming;
        Vec3d a = incoming.normalize(), b = forward.normalize();
        Vec3d tangent = a.add(b).normalize();
        // Circular-arc handle length: four equidistant cardinal knots form a smooth circle.
        double cosHalf = Math.sqrt(Math.max(0, (1 + Math.min(1, a.dotProduct(b))) * .5));
        double scale = 2.0 / (3.0 * (1.0 + cosHalf));
        return k.point.add(tangent.scale(scale * (outgoing ? forward.length() : -incoming.length())));
    }

    public static List<Vec3d> flatten(List<Knot> knots, boolean closed) {
        return flatten(knots, closed, null);
    }

    static List<Vec3d> flatten(List<Knot> knots, boolean closed, List<Integer> ends) {
        List<Vec3d> line = new ArrayList<>();
        if (knots.isEmpty()) return line;
        line.add(knots.get(0).point);
        int segments = closed && knots.size() >= 3 ? knots.size() : knots.size() - 1;
        for (int i = 0; i < segments; i++) {
            int j = (i + 1) % knots.size();
            subdivide(knots.get(i).point, handle(knots, closed, i, true),
                    handle(knots, closed, j, false), knots.get(j).point, 0, line);
            if (ends != null) ends.add(line.size() - 1);
        }
        return line;
    }

    private static void subdivide(Vec3d a, Vec3d b, Vec3d c, Vec3d d, int depth, List<Vec3d> line) {
        // Convex hull test bounds the error to 1/8 block, including curves that double back.
        if (depth == 16 || (chordDistanceSq(b, a, d) <= 1.0 / 64 && chordDistanceSq(c, a, d) <= 1.0 / 64)) {
            line.add(d);
            return;
        }
        Vec3d ab = mid(a, b), bc = mid(b, c), cd = mid(c, d);
        Vec3d left = mid(ab, bc), right = mid(bc, cd), split = mid(left, right);
        subdivide(a, ab, left, split, depth + 1, line);
        subdivide(split, right, cd, d, depth + 1, line);
    }

    private static Vec3d mid(Vec3d a, Vec3d b) { return a.add(b).scale(.5); }

    private static double chordDistanceSq(Vec3d p, Vec3d a, Vec3d b) {
        Vec3d chord = b.subtract(a);
        double lengthSq = chord.dotProduct(chord);
        if (lengthSq == 0) return p.squareDistanceTo(a);
        double t = Math.max(0, Math.min(1, p.subtract(a).dotProduct(chord) / lengthSq));
        return p.squareDistanceTo(a.add(chord.scale(t)));
    }

    private BezierPath() {}
}
