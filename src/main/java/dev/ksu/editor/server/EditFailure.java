package dev.ksu.editor.server;

import dev.ksu.editor.network.EditorReply.Result;

final class EditFailure extends RuntimeException {
    final Result reason;
    final net.minecraft.util.math.BlockPos pos;
    EditFailure(Result reason) { this(reason,null); }
    EditFailure(Result reason, net.minecraft.util.math.BlockPos pos) {
        super(reason.name(), null, false, false);
        this.reason = reason;
        this.pos = pos;
    }
}
