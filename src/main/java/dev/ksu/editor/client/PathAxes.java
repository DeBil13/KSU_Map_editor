package dev.ksu.editor.client;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.opengl.GL11;

/** The rendered segments and pointer targets share one world-space gizmo and camera projection. */
final class PathAxes {
    enum Axis {
        X(1, 0, 0, 0xff6464), Y(0, 1, 0, 0x70e588), Z(0, 0, 1, 0x72aaff);
        final Vec3d unit;
        final int color;

        Axis(int x, int y, int z, int color) {
            unit = new Vec3d(x, y, z);
            this.color = color;
        }

        double component(Vec3d point) { return unit.dotProduct(point); }

        Vec3d with(Vec3d point, double value) {
            switch (this) {
                case X: return new Vec3d(value, point.y, point.z);
                case Y: return new Vec3d(point.x, value, point.z);
                default: return new Vec3d(point.x, point.y, value);
            }
        }

        /** Signed distance along this axis to the closest point to the forward mouse ray. */
        double offset(Vec3d knot, Vec3d near, Vec3d far) {
            if (near == null || far == null) return Double.NaN;
            Vec3d ray = far.subtract(near).normalize(), w = near.subtract(knot);
            double b = component(ray), divisor = 1 - b * b;
            if (ray.equals(Vec3d.ZERO) || divisor < 1e-6) return Double.NaN;
            double alongRay = w.dotProduct(ray);
            double s = (component(w) - b * alongRay) / divisor;
            return b * s >= alongRay ? s : Double.NaN;
        }
    }

    private static final class Guide {
        final Axis axis;
        Vec3d minus, plus;
        boolean visible;
        Guide(Axis axis) { this.axis = axis; }
    }

    private final DecimalFormat coordinate = new DecimalFormat("0.###", DecimalFormatSymbols.getInstance(Locale.ROOT));
    private final Guide[] guides = {new Guide(Axis.X), new Guide(Axis.Y), new Guide(Axis.Z)};
    private Vec3d center, pixel;
    private double length, scale;

    /** A unit grid lands on block centres, including on the negative side of world zero. */
    static double snap(double value, double step) {
        return step == 0 ? value : .5 + Math.floor((value - .5) / step + .5) * step;
    }

    static Vec3d snap(Vec3d p, double step) {
        return new Vec3d(snap(p.x, step), snap(p.y, step), snap(p.z, step));
    }

    void update(WorldOverlay view, Vec3d knot, double guiScale) {
        center = knot;
        pixel = knot == null ? null : view.project(knot);
        scale = guiScale;
        if (!visible(pixel)) { center = null; return; }
        Vec3d side = view.unproject((int) Math.round(pixel.x + 38 * scale), (int) Math.round(pixel.y), (float) pixel.z);
        if (side == null) { center = null; return; }
        length = side.distanceTo(center);
        for (Guide g : guides) {
            g.minus = view.project(at(g.axis, -.7 * length));
            g.plus = view.project(at(g.axis, length));
            g.visible = visible(g.minus) && visible(g.plus)
                    && Math.hypot(g.plus.x - pixel.x, g.plus.y - pixel.y) >= 10 * scale;
        }
    }

    private static boolean visible(Vec3d p) { return p != null && p.z >= 0 && p.z < 1; }
    private Vec3d at(Axis a, double offset) { return center.add(a.unit.scale(offset)); }

    Axis pick(int x, int y) {
        if (center == null || Math.hypot(x - pixel.x, y - pixel.y) < 8 * scale) return null;
        Axis best = null;
        double distance = 5 * scale;
        for (Guide g : guides) {
            if (!g.visible) continue;
            double dx = g.plus.x - g.minus.x, dy = g.plus.y - g.minus.y;
            double t = ((x - g.minus.x) * dx + (y - g.minus.y) * dy) / (dx * dx + dy * dy);
            t = Math.max(0, Math.min(1, t));
            double d = Math.hypot(x - g.minus.x - t * dx, y - g.minus.y - t * dy);
            if (d < distance) { best = g.axis; distance = d; }
        }
        return best;
    }

    void draw(Vec3d origin, double grid, Axis active) {
        if (center == null) return;
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        buf.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        for (Guide g : guides) {
            if (!g.visible) continue;
            int color = g.axis == active ? 0xffea96 : g.axis.color;
            int muted = (color & 0xfefefe) >> 1;
            PathOverlay.vertex(buf, at(g.axis, -.7 * length), origin, muted);
            PathOverlay.vertex(buf, center, origin, muted);
            PathOverlay.vertex(buf, center, origin, color);
            PathOverlay.vertex(buf, at(g.axis, length), origin, color);
        }
        tess.draw();
        if (grid == 0 || length <= 0) return;
        // At a distance draw fewer ticks, keeping every mark on an actual grid coordinate.
        double stride = grid;
        while (length / stride > 8) stride *= 2;
        GL11.glPointSize((float) (2.5 * scale));
        buf.begin(GL11.GL_POINTS, DefaultVertexFormats.POSITION_COLOR);
        for (Guide g : guides) {
            if (!g.visible) continue;
            double c = g.axis.component(center);
            long first = (long) Math.ceil((c - .7 * length - .5) / stride);
            long last = (long) Math.floor((c + length - .5) / stride);
            for (long i = first; i <= last; i++)
                PathOverlay.vertex(buf, g.axis.with(center, .5 + i * stride), origin, g.axis.color);
        }
        tess.draw();
    }

    void labels(FontRenderer font, int width, int height, Axis active) {
        if (center == null) return;
        Minecraft mc = Minecraft.getMinecraft();
        for (Guide g : guides) {
            if (!g.visible) continue;
            int x = (int) Math.round(g.plus.x * width / mc.displayWidth);
            int y = height - 1 - (int) Math.round(g.plus.y * height / mc.displayHeight);
            String label = g.axis == active ? g.axis.name() + " " + coordinate.format(g.axis.component(center)) : g.axis.name();
            font.drawStringWithShadow(label, x - 2, y - 4, g.axis == active ? 0xffea96 : g.axis.color);
        }
    }
}
