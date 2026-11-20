package dev.ksu.editor.tool;

import net.minecraft.util.math.BlockPos;

public final class Box {
    public final BlockPos min, max;

    public Box(BlockPos a, BlockPos b) {
        min = new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()));
        max = new BlockPos(Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ()));
    }

    public boolean contains(BlockPos p) {
        return p.getX() >= min.getX() && p.getX() <= max.getX() && p.getY() >= min.getY()
                && p.getY() <= max.getY() && p.getZ() >= min.getZ() && p.getZ() <= max.getZ();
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
