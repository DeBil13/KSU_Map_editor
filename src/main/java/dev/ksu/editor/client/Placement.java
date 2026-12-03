package dev.ksu.editor.client;

import dev.ksu.editor.network.EditorReply;
import dev.ksu.editor.structure.*;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.EnumFacing;

final class Placement {
    final int id;
    final StructureAction kind;
    final StructureData original;
    Orientation orientation = Orientation.IDENTITY;
    StructureData shape;
    BlockPos origin;
    int axis = 1;
    private EnumFacing surface;
    void attach(BlockPos adjacent, EnumFacing normal) {
        surface = normal;
        centerAt(adjacent);
    }

    EnumFacing normal() { return surface == null ? EnumFacing.UP : surface; }

    private BlockPos pivotOffset() {
        dev.ksu.editor.tool.Box bounds = shape.bounds(BlockPos.ORIGIN);
        return surface == null ? bounds.centerCell() : bounds.contactCell(surface);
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
