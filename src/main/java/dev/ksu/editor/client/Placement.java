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
    }

    boolean canMove() { return kind != StructureAction.DELETE; }

    void change(Orientation candidate) {
        // Compute first: an unsupported block orientation leaves the previous preview usable.
        shape = original.transformed(candidate);
        orientation = candidate;
    }
}
