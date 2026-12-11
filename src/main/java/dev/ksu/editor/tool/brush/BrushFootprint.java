package dev.ksu.editor.tool.brush;

import dev.ksu.editor.tool.Box;
import dev.ksu.editor.tool.PathTool;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;

/** Integer cross-sections in the plane of the hit face. Terrain tools use the horizontal plane. */
public final class BrushFootprint {
    final int radius;
    final String form;
    final double boundary;
    final boolean square, flat;

    public BrushFootprint(String form, int radius) {
        this.form = form;
        this.radius = radius;
        // Count voxel centers inside the sphere inscribed in its (2r + 1)-block box.
        boundary = form.equals("sphere") ? radius + 0.5 : radius;
        square = form.equals("square") || form.equals("cube");
        flat = form.equals("square") || form.equals("circle");
    }

    double distance(long u, long v) {
        return square ? Math.max(Math.abs(u), Math.abs(v)) : Math.hypot(u, v);
    }

    int depth(double distance) {
        if (flat) return 1;
        if (form.equals("cone")) return layers(Math.max(0, radius - distance));
        if (form.equals("sphere")) return layers(Math.sqrt(Math.max(0, boundary * boundary - Math.rint(distance * distance))));
        return layers(radius);
    }

    private static int layers(double distance) { return (int)Math.min(Integer.MAX_VALUE, 1L + (long)distance); }

    double coverage(double distance, int strength, int feather) {
        if (feather == 0) return strength;
        return strength * Math.min(1, Math.max(0, (1 - distance / (radius + .5)) * 100 / feather));
    }

    interface Visitor { void visit(BlockPos point, double distance); }

    java.util.function.BooleanSupplier columns(BlockPos center, EnumFacing face, Box clip, Visitor visitor) {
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
        if (u0 > u1 || v0 > v1) return () -> false;
        if (!square) {
            double nearest = v0 > 0 ? v0 : v1 < 0 ? -v1 : 0;
            long span = (long)Math.sqrt(boundary*boundary - nearest*nearest);
            u0 = Math.max(u0,-span); u1 = Math.min(u1,span);
        }
        final long firstU = u0, lastU = u1, firstV = v0, lastV = v1;
        return new java.util.function.BooleanSupplier() {
            long du = firstU, dv, end;
            boolean newRow = true;

            public boolean getAsBoolean() {
                if (du > lastU) return false;
                if (newRow) {
                    long span = square ? radius : (long)Math.sqrt(boundary*boundary - (double)du*du);
                    dv = Math.max(firstV,-span);
                    end = Math.min(lastV,span);
                    newRow = false;
                }
                if (dv <= end) {
                    long x = center.getX() + (u == 0 ? du : v == 0 ? dv : 0);
                    long y = center.getY() + (u == 1 ? du : v == 1 ? dv : 0);
                    long z = center.getZ() + (u == 2 ? du : v == 2 ? dv : 0);
                    double d = distance(du,dv++);
                    if (dv > end) { du++; newRow = true; }
                    visitor.visit(position(x,y,z),d);
                    return true;
                }
                if (dv > end) { du++; newRow = true; }
                return true;
            }
        };
    }

    static long coordinate(BlockPos p, int axis) { return axis == 0 ? p.getX() : axis == 1 ? p.getY() : p.getZ(); }
    static BlockPos position(long x, long y, long z) {
        if (x < -30000000 || x >= 30000000 || z < -30000000 || z >= 30000000 || y < 0 || y > 255)
            throw new PathTool.Rejected(PathTool.Problem.RANGE);
        return new BlockPos((int)x, (int)y, (int)z);
    }
}
