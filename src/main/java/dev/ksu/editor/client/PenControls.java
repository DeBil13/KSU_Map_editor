package dev.ksu.editor.client;

import java.util.function.Consumer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.Vec3d;
import static dev.ksu.editor.client.EditorDesk.tr;

/** Commands act on the selected knot or draft; scalar pen settings use the standard tool inspector. */
final class PenControls extends ClientToolControls {
    @Override void populate(FloatingPanel panel, EditorModel model, Consumer<EditorDialog.Mode> dialog) {
        PenDraft d = model.pen;
        boolean ready = !model.pending && !d.editing();
        boolean selected = ready && d.selected >= 0;
        Vec3d p = d.selectedPoint();
        if (p == null) panel.row(tr("ksu.pen.nodes", d.knots.size()), null, ItemStack.EMPTY,
                tr("ksu.pen.controls", EditorKeys.APPLY.getDisplayName(), EditorKeys.DELETE.getDisplayName()), false, null);
        else panel.row(tr("ksu.pen.nodeXYZ", d.selected + 1, d.knots.size()), "actions/axis", ItemStack.EMPTY,
                tr("ksu.pen.positionTip", p.x, p.y, p.z, EditorKeys.PEN_POSITION.getDisplayName(),
                        EditorKeys.PEN_EXTEND.getDisplayName()), false,
                selected ? () -> dialog.accept(EditorDialog.Mode.KNOT) : null);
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
