package dev.ksu.editor.client;

import net.minecraft.item.ItemStack;
import static dev.ksu.editor.client.EditorDesk.tr;

/** Commands act on the selected knot or draft; scalar pen settings use the standard tool inspector. */
final class PenControls extends ClientToolControls {
    @Override void populate(FloatingPanel panel, EditorModel model) {
        PenDraft d = model.pen;
        boolean ready = !model.pending && !d.editing();
        boolean selected = ready && d.selected >= 0;
        panel.row(tr("ksu.pen.nodes", d.knots.size()), null, ItemStack.EMPTY,
                tr("ksu.pen.controls", EditorKeys.APPLY.getDisplayName(), EditorKeys.DELETE.getDisplayName()), false, null);
        panel.tile("actions/pen_loop", ItemStack.EMPTY,
                tr(d.closed ? "ksu.pen.open" : "ksu.pen.close", EditorKeys.PEN_CLOSE.getDisplayName()), d.closed,
                ready && d.knots.size() >= 3 ? d::toggleClosed : null);
        panel.tile("actions/pen_smooth", ItemStack.EMPTY, tr("ksu.pen.smooth", EditorKeys.PEN_AUTO.getDisplayName()),
                false, selected ? () -> d.setHandles(true) : null);
        panel.tile("actions/pen_corner", ItemStack.EMPTY, tr("ksu.pen.corner"), false,
                selected ? () -> d.setHandles(false) : null);
        panel.tile("actions/delete", ItemStack.EMPTY, tr("ksu.pen.remove", EditorKeys.DELETE.getDisplayName()), false,
                selected ? d::remove : null);
        panel.tile("actions/confirm", ItemStack.EMPTY, tr("ksu.pen.apply", EditorKeys.CONFIRM.getDisplayName()), false,
                ready && d.knots.size() >= 2 ? model::applyPen : null);
    }
    @Override long revision(EditorModel model) {
        long revision = model.pen.revision * 4;
        if (model.pen.editing()) revision++;
        if (model.pending) revision += 2;
        return revision;
    }
}
