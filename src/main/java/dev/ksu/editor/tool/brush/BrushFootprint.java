package dev.ksu.editor.tool.brush;

import dev.ksu.editor.tool.Box;
import dev.ksu.editor.tool.PathTool;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;

/** Integer cross-sections in the plane of the hit face. Terrain tools use the horizontal plane. */
public final class BrushFootprint {
    final int radius;
    final String form;
    final boolean square, flat;

    public BrushFootprint(String form, int radius) {
        this.form = form;
        this.radius = radius;
        square = form.equals("square") || form.equals("cube");
        flat = form.equals("square") || form.equals("circle");
    }

    double distance(long u, long v) {
        return square ? Math.max(Math.abs(u), Math.abs(v)) : Math.hypot(u, v);
    }

    int depth(double distance) {
        if (flat) return 1;
        double ratio = distance / (radius + .5);
        if (form.equals("cone")) return layers(radius * Math.max(0, 1 - ratio));
        if (form.equals("sphere")) return layers(radius * Math.sqrt(Math.max(0, 1 - ratio * ratio)));
        return layers(radius);
    }

    private static int layers(double distance) { return (int)Math.min(Integer.MAX_VALUE, 1L + (long)distance); }

    double coverage(double distance, int strength, int feather) {
        if (feather == 0) return strength;
        return strength * Math.min(1, Math.max(0, (1 - distance / (radius + .5)) * 100 / feather));
    }

    interface Visitor { void visit(BlockPos point, double distance); }

    void visit(BlockPos center, EnumFacing face, Box clip, Visitor visitor) {
        int normal = face.getAxis().ordinal(), u = normal == 0 ? 2 : 0, v = 3 - normal - u;
        long uc = coordinate(center,u), vc = coordinate(center,v);
        long u0 = -radius, u1 = radius, v0 = -radius, v1 = radius;
        if (clip != null) {
            u0 = Math.max(u0, coordinate(clip.min,u) - uc);
            u1 = Math.min(u1, coordinate(clip.max,u) - uc);
            v0 = Math.max(v0, coordinate(clip.min,v) - vc);
            v1 = Math.min(v1, coordinate(clip.max,v) - vc);
        }
        if (u == 1) { u0 = Math.max(u0,-uc); u1 = Math.min(u1,255-uc); }
        if (v == 1) { v0 = Math.max(v0,-vc); v1 = Math.min(v1,255-vc); }
        if (u0 > u1 || v0 > v1) return;
        if (!square) {
            double nearest = v0 > 0 ? v0 : v1 < 0 ? -v1 : 0;
            long span = (long)Math.sqrt((double)radius*radius - nearest*nearest);
            u0 = Math.max(u0,-span); u1 = Math.min(u1,span);
        }
        for (long du = u0; du <= u1; du++) {
            long span = square ? radius : (long)Math.sqrt((double)radius * radius - (double)du * du);
            for (long dv = Math.max(v0, -span); dv <= Math.min(v1, span); dv++) {
                long x = center.getX() + (u == 0 ? du : v == 0 ? dv : 0);
                long y = center.getY() + (u == 1 ? du : v == 1 ? dv : 0);
                long z = center.getZ() + (u == 2 ? du : v == 2 ? dv : 0);
                if (y < 0 || y > 255) continue;
                visitor.visit(position(x,y,z), distance(du,dv));
            }
        }
    }

    static long coordinate(BlockPos p, int axis) { return axis == 0 ? p.getX() : axis == 1 ? p.getY() : p.getZ(); }
    static BlockPos position(long x, long y, long z) {
        if (x < -30000000 || x >= 30000000 || z < -30000000 || z >= 30000000 || y < 0 || y > 255)
            throw new PathTool.Rejected(PathTool.Problem.RANGE);
        return new BlockPos((int)x, (int)y, (int)z);
    }
}
