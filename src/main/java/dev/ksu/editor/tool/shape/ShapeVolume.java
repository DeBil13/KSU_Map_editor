package dev.ksu.editor.tool.shape;

import dev.ksu.editor.tool.Box;
import dev.ksu.editor.tool.PathTool;
import net.minecraft.util.math.BlockPos;

/** Rasterizes a shape at block centers, yielding inclusive vertical runs. */
public final class ShapeVolume {
    public interface Column { void visit(int x, int z, long bottom, long top); }

    public final BrushShape shape;
    public final int axis;
    public final long x0, y0, z0, x1, y1, z1;
    private final double cx, cy, cz, rx, ry, rz;
    private final boolean roundX, roundY, roundZ;

    public ShapeVolume(BrushShape shape, int axis, long x0, long y0, long z0, long x1, long y1, long z1) {
        if (axis < 0 || axis > 2) throw new IllegalArgumentException("shape axis");
        this.shape = shape;
        this.axis = axis;
        this.x0 = x0; this.y0 = y0; this.z0 = z0;
        this.x1 = x1; this.y1 = y1; this.z1 = z1;
        cx = (x0 + x1) * .5; cy = (y0 + y1) * .5; cz = (z0 + z1) * .5;
        rx = (x1 - x0 + 1) * .5; ry = (y1 - y0 + 1) * .5; rz = (z1 - z0 + 1) * .5;
        roundX = curved(0); roundY = curved(1); roundZ = curved(2);
    }

    private boolean curved(int dimension) {
        return shape == BrushShape.SPHERE || shape == BrushShape.CYLINDER && axis != dimension;
    }

    private static double sq(double x) { return x * x; }

    // Negative means the whole column lies outside the footprint.
    private double halfY(long x, long z) {
        if (x < x0 || x > x1 || z < z0 || z > z1) return -1;
        double left = 1 - (roundX ? sq((x - cx) / rx) : 0) - (roundZ ? sq((z - cz) / rz) : 0);
        if (left < 0) return -1;
        return roundY ? ry * Math.sqrt(left) : ry;
    }

    public boolean contains(BlockPos p) {
        double half = halfY(p.getX(), p.getZ());
        return half >= 0 && p.getY() >= y0 && p.getY() <= y1 && Math.abs(p.getY() - cy) <= half;
    }

    public void columns(Box clip, Column visitor) {
        columns(clip, true, visitor);
    }

    /** Terrain finds its surface separately, so initially only restrict its horizontal search area. */
    public void columns(Box clip, boolean clipHeight, Column visitor) {
        if (clip != null && (z0 > clip.max.getZ() || z1 < clip.min.getZ()
                || clipHeight && (y0 > clip.max.getY() || y1 < clip.min.getY()))) return;
        long firstX = clip == null ? x0 : Math.max(x0, clip.min.getX());
        long lastX = clip == null ? x1 : Math.min(x1, clip.max.getX());
        for (long x = firstX; x <= lastX; x++) {
            double zSpan = roundZ && roundX ? rz * Math.sqrt(1 - sq((x - cx) / rx)) : rz;
            long firstZ = (long) Math.ceil(cz - zSpan), lastZ = (long) Math.floor(cz + zSpan);
            if (clip != null) {
                firstZ = Math.max(firstZ, clip.min.getZ());
                lastZ = Math.min(lastZ, clip.max.getZ());
            }
            for (long z = firstZ; z <= lastZ; z++) {
                double half = halfY(x, z);
                if (half < 0) continue;
                long bot = (long) Math.ceil(cy - half), top = (long) Math.floor(cy + half);
                if (clip != null && clipHeight) {
                    ShapeVolume region = clip.volume;
                    double other = region.halfY(x, z);
                    if (other < 0) continue;
                    bot = Math.max(bot, (long) Math.ceil(region.cy - other));
                    top = Math.min(top, (long) Math.floor(region.cy + other));
                }
                if (bot > top) continue;
                if (x < Integer.MIN_VALUE || x > Integer.MAX_VALUE || z < Integer.MIN_VALUE || z > Integer.MAX_VALUE)
                    throw new PathTool.Rejected(PathTool.Problem.RANGE);
                visitor.visit((int) x, (int) z, bot, top);
            }
        }
    }
}
