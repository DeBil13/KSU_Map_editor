package dev.ksu.editor.server;

import dev.ksu.editor.network.EditorReply.Result;

final class EditFailure extends RuntimeException {
    final Result reason;
    EditFailure(Result reason) {
        super(reason.name(), null, false, false);
        this.reason = reason;
    }
}
