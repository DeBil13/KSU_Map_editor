package dev.ksu.editor.client;
import dev.ksu.editor.tool.Box;
import dev.ksu.editor.tool.shape.BrushShape;
import java.util.Locale;

import dev.ksu.editor.structure.StructureAction;
import java.util.function.Consumer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import static dev.ksu.editor.client.EditorDesk.tr;

final class SelectionControls extends ClientToolControls {
    void populate(FloatingPanel panel, EditorModel m, Consumer<EditorDialog.Mode> dialog) {
        panel.tile("actions/confirm",ItemStack.EMPTY,tr("ksu.key.fill"),false,m.selection == null ? null : m::fillSelection);
        panel.tile("actions/bounds",ItemStack.EMPTY,tr("ksu.dialog.bounds"),false,() -> dialog.accept(EditorDialog.Mode.BOUNDS));
        panel.row(EditorDesk.tr(m.moveRegion ? "ksu.region.move" : "ksu.region.size"), "actions/axis",
                ItemStack.EMPTY, EditorDesk.tr("ksu.region.tip", EditorKeys.EXTRUDE.getDisplayName()),
                m.moveRegion, () -> m.moveRegion = !m.moveRegion);
    }
    long revision(EditorModel m) { return m.moveRegion ? 1 : 0; }

    @Override boolean context(WorldContext menu,EditorScreen screen,int x,int y,double scale,RayTraceResult hit) {
        EditorModel m = screen.model;
        if (m.selection == null) return false;
        EnumFacing face = screen.worldOverlay.handles.faceAt(m,screen.worldOverlay,x,y,scale);
        Box box = m.selection;
        Vec3d near = screen.worldOverlay.unproject(x,y,0), far = screen.worldOverlay.unproject(x,y,.9f);
        AxisAlignedBB bounds = new AxisAlignedBB(box.min,box.max.add(1,1,1));
        Vec3d end = hit != null ? hit.hitVec : near == null || far == null ? null :
                near.add(far.subtract(near).normalize().scale(near.distanceTo(new Vec3d(box.max))+
                        new Vec3d(box.min).distanceTo(new Vec3d(box.max))+4));
        boolean inside = near != null && end != null && (bounds.contains(near) || bounds.calculateIntercept(near,end) != null);
        if (face != null || inside && box.volume.shape == BrushShape.CUBE || hit != null && box.contains(hit.getBlockPos())) {
            menu.valid = () -> box == m.selection;
            menu.title = tr("ksu.tool.select")+" "+(face == null ? box.dimensions() : face.getAxis().getName().toUpperCase(Locale.ROOT)+(face.getAxisDirection().getOffset()>0 ? "+" : "−"));
            if (face != null) {
                menu.add("ksu.context.expand",() -> m.resizeFace(face,face.getAxisDirection().getOffset()*NumberButtons.step()));
                menu.add("ksu.context.shrink",() -> m.resizeFace(face,-face.getAxisDirection().getOffset()*NumberButtons.step()));
            }
            menu.add("ksu.dialog.center",() -> screen.openDialog(EditorDialog.Mode.CENTER,null));
            menu.add("ksu.dialog.bounds",() -> screen.openDialog(EditorDialog.Mode.BOUNDS,null));
            menu.add("ksu.context.copy",() -> m.structure(StructureAction.COPY,null));
            menu.add("ksu.context.cut",() -> m.structure(StructureAction.CUT,null));
            menu.add("ksu.context.export",() -> m.structure(StructureAction.EXPORT,null));
            menu.add("ksu.context.delete",() -> m.structure(StructureAction.DELETE,null));
            return true;
        }
        return false;
    }
}
