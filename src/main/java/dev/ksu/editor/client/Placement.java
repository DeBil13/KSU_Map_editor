package dev.ksu.editor.client;

import dev.ksu.editor.network.EditorReply;
import dev.ksu.editor.structure.*;
import net.minecraft.util.math.BlockPos;

final class Placement {
    final int id;
    final StructureAction kind;
    final StructureData original;
    Orientation orientation = Orientation.IDENTITY;
    StructureData shape;
    BlockPos origin;
    int axis = 1;
    private net.minecraft.util.EnumFacing surface;
    void attach(BlockPos adjacent, net.minecraft.util.EnumFacing normal) {
        surface = normal;
        centerAt(adjacent);
    }

    private int offset(net.minecraft.util.EnumFacing.Axis axis, int size) {
        if (surface == null || surface.getAxis() != axis) return (size-1)/2;
        return surface.getAxisDirection() == net.minecraft.util.EnumFacing.AxisDirection.POSITIVE ? 0 : size-1;
    }

    private BlockPos pivotOffset() {
        return new BlockPos(offset(net.minecraft.util.EnumFacing.Axis.X,shape.width),
                offset(net.minecraft.util.EnumFacing.Axis.Y,shape.height),offset(net.minecraft.util.EnumFacing.Axis.Z,shape.length));
    }

    Placement(EditorReply reply) {
        id = reply.stage;
        kind = reply.operation;
        original = shape = reply.data;
        origin = reply.anchor;
        if (!kind.usesSource()) centerAt(reply.anchor);
    }

    boolean canMove() { return kind != StructureAction.DELETE; }

    BlockPos center() { return origin.add(pivotOffset()); }
    void centerAt(BlockPos position) { origin = position.subtract(pivotOffset()); }

    void change(Orientation candidate) {
        // Compute first: an unsupported block orientation leaves the previous preview usable.
        BlockPos pivot = center();
        shape = original.transformed(candidate);
        centerAt(pivot);
        orientation = candidate;
    }
}
