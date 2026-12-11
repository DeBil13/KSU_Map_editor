package dev.ksu.editor.tool;

import net.minecraft.util.math.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.Vec3d;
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

    /** Lower central cell on an even-sized axis. */
    public BlockPos centerCell() {
        return min.add((max.getX() - min.getX()) / 2, (max.getY() - min.getY()) / 2, (max.getZ() - min.getZ()) / 2);
    }

    public BlockPos contactCell(EnumFacing normal) {
        BlockPos center = centerCell();
        switch (normal.getAxis()) {
            case X: return new BlockPos(normal == EnumFacing.EAST ? min.getX() : max.getX(),center.getY(),center.getZ());
            case Y: return new BlockPos(center.getX(),normal == EnumFacing.UP ? min.getY() : max.getY(),center.getZ());
            default: return new BlockPos(center.getX(),center.getY(),normal == EnumFacing.SOUTH ? min.getZ() : max.getZ());
        }
    }

    public Box centeredAt(BlockPos target) {
        BlockPos delta = target.subtract(centerCell());
        return new Box(min.add(delta), max.add(delta), volume.shape, volume.axis);
    }

    public Vec3d faceCenter(EnumFacing face) {
        Vec3d center = new Vec3d(min).add(new Vec3d(max)).add(1, 1, 1).scale(.5);
        return center.add(face.getXOffset() * (max.getX() - min.getX() + 1) * .5,
                face.getYOffset() * (max.getY() - min.getY() + 1) * .5,
                face.getZOffset() * (max.getZ() - min.getZ() + 1) * .5);
    }

    /** Signed displacement in world coordinates. A square stays one layer thick on its normal. */
    public Box resizeFace(EnumFacing face, int offset) {
        int axis = face.getAxis().ordinal();
        boolean positive = face.getAxisDirection() == EnumFacing.AxisDirection.POSITIVE;
        int lo = axis == 0 ? min.getX() : axis == 1 ? min.getY() : min.getZ();
        int hi = axis == 0 ? max.getX() : axis == 1 ? max.getY() : max.getZ();
        boolean flat = volume.shape == BrushShape.SQUARE && volume.axis == axis;
        long value = (long) (positive ? hi : lo) + offset;
        int lower = axis == 1 ? 0 : -30000000, upper = axis == 1 ? 255 : 29999999;
        if (!flat) {
            if (positive) lower = lo;
            else upper = hi;
        }
        int bounded = (int) Math.max(lower, Math.min(upper, value));
        int movement = bounded - (positive ? hi : lo);
        EnumFacing direction = EnumFacing.getFacingFromAxis(EnumFacing.AxisDirection.POSITIVE, face.getAxis());
        return new Box(!positive || flat ? min.offset(direction, movement) : min,
                positive || flat ? max.offset(direction, movement) : max, volume.shape, volume.axis);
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
