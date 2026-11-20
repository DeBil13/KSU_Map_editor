package dev.ksu.editor.tool;

import net.minecraft.util.math.BlockPos;
import dev.ksu.editor.tool.shape.*;

public final class Box {
    public final BlockPos min, max;
    public final ShapeVolume volume;

    public Box(BlockPos a, BlockPos b) { this(a, b, BrushShape.CUBE, 1); }

    public Box(BlockPos a, BlockPos b, BrushShape shape, int axis) {
        min = new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()));
        max = new BlockPos(Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ()));
        volume = new ShapeVolume(shape, axis, min.getX(), min.getY(), min.getZ(), max.getX(), max.getY(), max.getZ());
    }

    public boolean contains(BlockPos p) {
        return volume.contains(p);
    }

    public boolean exceedsVolume(long limit) {
        if (limit == 0) return false;
        long x = (long) max.getX() - min.getX() + 1, y = (long) max.getY() - min.getY() + 1;
        long z = (long) max.getZ() - min.getZ() + 1;
        return x > limit / y / z;
    }

    public String dimensions() {
        return (max.getX() - min.getX() + 1) + " × " + (max.getY() - min.getY() + 1)
                + " × " + (max.getZ() - min.getZ() + 1);
    }
}
