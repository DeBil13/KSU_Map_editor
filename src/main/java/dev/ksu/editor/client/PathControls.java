package dev.ksu.editor.client;
import net.minecraft.util.math.RayTraceResult;

import java.util.function.Consumer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.Vec3d;
import static dev.ksu.editor.client.EditorDesk.tr;

/** Commands act on the selected knot or draft; scalar path settings use the standard tool inspector. */
final class PathControls extends ClientToolControls {
    @Override boolean context(WorldContext menu,EditorScreen screen,int x,int y,double scale,RayTraceResult hit) {
        EditorModel m = screen.model;
        PathDraft draft = m.draft();
        int index = screen.pathInput.knotIndexAt(x,y,scale);
        if (index >= 0) {
            draft.selectKnot(index);
            long revision = draft.revision;
            menu.valid = () -> draft.revision == revision && !draft.editing();
            menu.title = tr("ksu.pen.nodeXYZ",index+1,draft.knots.size());
            menu.add("ksu.dialog.knot",() -> screen.openDialog(EditorDialog.Mode.KNOT,null));
            if (m.tool.path.tangents) {
                menu.add("ksu.context.smooth",() -> draft.setHandles(true));
                menu.add("ksu.context.corner",() -> draft.setHandles(false));
            }
            if (index > 0) menu.add("ksu.context.earlier",() -> draft.reorderSelected(index-1));
            if (index+1 < draft.knots.size()) menu.add("ksu.context.later",() -> draft.reorderSelected(index+1));
            menu.add("ksu.context.removeNode",draft::remove);
            return true;
        }
        Runnable insert = screen.pathInput.insertAt(x,y,scale);
        if (insert != null) {
            long revision = draft.revision;
            menu.valid = () -> draft.revision == revision;
            menu.title = tr(m.tool.key());
            menu.add("ksu.context.insert",insert);
            return true;
        }
        return false;
    }

    @Override void populate(FloatingPanel panel, EditorModel model, Consumer<EditorDialog.Mode> dialog) {
        PathDraft d = model.draft();
        boolean ready = !model.pending && !d.editing();
        boolean selected = ready && d.selected >= 0;
        Vec3d p = d.selectedPoint();
        panel.row(tr("ksu.extrude.mode"), "actions/height", ItemStack.EMPTY,
                tr("ksu.extrude.tip", EditorKeys.EXTRUDE.getDisplayName()), d.extruding(),
                ready && d.canExtrude() ? model::toggleExtrusion : null);
        if (d.extruding()) {
            panel.row(tr(d.localExtrusion() ? "ksu.extrude.local" : "ksu.extrude.global"), "actions/next",
                    ItemStack.EMPTY, tr("ksu.extrude.scopeTip"), false, ready ? d::toggleScope : null);
            if (d.localExtrusion()) {
                panel.row(tr("ksu.pen.nodeXYZ", d.selected + 1, d.knots.size()), "actions/axis", ItemStack.EMPTY,
                        tr("ksu.extrude.select"), false, null);
                panel.row(tr("ksu.extrude.reset"), "actions/undo", ItemStack.EMPTY, tr("ksu.extrude.resetTip"), false,
                        ready && d.knots.get(d.selected).local() ? () -> d.sectionSelected(null, null, null) : null);
            }
            confirm(panel, model, ready);
            return;
        }
        if (p == null) panel.row(tr("ksu.pen.nodes", d.knots.size()), null, ItemStack.EMPTY,
                tr(model.tool.path.tangents ? "ksu.pen.controls" : "ksu.line.controls", EditorKeys.APPLY.getDisplayName(), EditorKeys.DELETE.getDisplayName()), false, null);
        else panel.row(tr("ksu.pen.nodeXYZ", d.selected + 1, d.knots.size()), "actions/axis", ItemStack.EMPTY,
                tr("ksu.pen.positionTip", p.x, p.y, p.z, EditorKeys.PATH_POSITION.getDisplayName(),
                        EditorKeys.PATH_EXTEND.getDisplayName(), EditorKeys.PATH_REORDER.getDisplayName()), false,
                selected ? () -> dialog.accept(EditorDialog.Mode.KNOT) : null);
        panel.tile("actions/pen_loop", ItemStack.EMPTY,
                tr(d.closed ? "ksu.pen.open" : "ksu.pen.close", EditorKeys.PATH_CLOSE.getDisplayName()), d.closed,
                ready && d.knots.size() >= 3 ? d::toggleClosed : null);
        if (model.tool.path.tangents) {
            panel.tile("actions/pen_smooth", ItemStack.EMPTY, tr("ksu.pen.smooth", EditorKeys.PEN_AUTO.getDisplayName()),
                    false, selected ? () -> d.setHandles(true) : null);
            panel.tile("actions/pen_corner", ItemStack.EMPTY, tr("ksu.pen.corner"), false,
                    selected ? () -> d.setHandles(false) : null);
        }
        panel.tile("actions/delete", ItemStack.EMPTY, tr("ksu.pen.remove", EditorKeys.DELETE.getDisplayName()), false,
                selected ? d::remove : null);
        confirm(panel, model, ready && d.knots.size() >= 2);
    }

    private void confirm(FloatingPanel panel, EditorModel model, boolean ready) {
        panel.tile("actions/confirm", ItemStack.EMPTY, tr("ksu.pen.apply", EditorKeys.CONFIRM.getDisplayName()), false,
                ready ? model::applyPath : null);
    }
    @Override long revision(EditorModel model) {
        long revision = model.draft().revision * 4;
        if (model.editingPath()) revision++;
        if (model.pending) revision += 2;
        return revision;
    }
}
