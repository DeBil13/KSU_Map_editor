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

    Placement(EditorReply reply) {
        id = reply.stage;
        kind = reply.operation;
        original = shape = reply.data;
        origin = reply.anchor;
        if (!kind.usesSource()) centerAt(reply.anchor);
    }

    boolean canMove() { return kind != StructureAction.DELETE; }

    BlockPos center() { return shape.bounds(origin).centerCell(); }
    void centerAt(BlockPos position) { origin = shape.bounds(origin).centeredAt(position).min; }

    void change(Orientation candidate) {
        // Compute first: an unsupported block orientation leaves the previous preview usable.
        BlockPos pivot = center();
        shape = original.transformed(candidate);
        centerAt(pivot);
        orientation = candidate;
    }
}
