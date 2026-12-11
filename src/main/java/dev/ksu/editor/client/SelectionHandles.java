package dev.ksu.editor.client;

import dev.ksu.editor.tool.Box;
import dev.ksu.editor.tool.Tool;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.opengl.GL11;

/** All six handles are anchored to the current faces, including during a drag. */
final class SelectionHandles {
    private EnumFacing hovered, active;
    private Box original, preview;
    private final PathAxes moveAxes = new PathAxes();
    private PathAxes.Axis moveAxis, hoverAxis;
    private Placement movingPlacement;
    private double start;
    private Vec3d dragPivot;
    private int displacement;

    boolean dragging() { return active != null || moveAxis != null; }
    Box displayed(Box selection) { return dragging() && movingPlacement == null ? preview : selection; }

    boolean cancel() {
        boolean captured = dragging();
        if (movingPlacement != null) movingPlacement.origin = original.min;
        movingPlacement = null;
        moveAxis = null;
        active = hovered = null;
        original = preview = null;
        return captured;
    }

    private boolean enabled(EditorModel m) {
        return m.tool == Tool.SELECT && m.selection != null && !m.pending && m.anchor == null
                && m.pick == EditorModel.Pick.NONE && m.placement == null;
    }

    private static Box movable(EditorModel m) {
        if (m.pending || m.pick != EditorModel.Pick.NONE) return null;
        if (m.placement != null) return m.placement.canMove() ? m.placement.shape.bounds(m.placement.origin) : null;
        return m.tool == Tool.SELECT && m.moveRegion && m.anchor == null ? m.selection : null;
    }

    void drawAxes(EditorModel m, WorldOverlay view, Vec3d camera, double scale, int x, int y) {
        Box box = movable(m);
        if (box != null && dragging()) box = preview;
        Vec3d pivot = box == null ? null : new Vec3d(m.placement == null ? box.centerCell() : m.placement.center()).add(.5,.5,.5);
        moveAxes.update(view, pivot, scale);
        hoverAxis = moveAxis == null ? moveAxes.pick(x, y) : moveAxis;
        if (pivot != null) {
            GlStateManager.disableDepth();
            moveAxes.draw(camera, 1, hoverAxis);
            GlStateManager.enableDepth();
        }
    }

    void labels(net.minecraft.client.gui.FontRenderer font, int width, int height) {
        moveAxes.labels(font, width, height, hoverAxis);
    }

    boolean begin(EditorModel m, WorldOverlay view, int x, int y, double scale) {
        Box box = movable(m);
        if (box != null) {
            moveAxes.update(view, new Vec3d(m.placement == null ? box.centerCell() : m.placement.center()).add(.5,.5,.5), scale);
            moveAxis = moveAxes.pick(x, y);
            if (moveAxis == null) return false;
            original = preview = box;
            movingPlacement = m.placement;
            displacement = 0;
            dragPivot = new Vec3d(m.placement == null ? box.centerCell() : m.placement.center()).add(.5,.5,.5);
            start = offset(view, x, y);
            if (!Double.isFinite(start)) { cancel(); return false; }
            return true;
        }
        if (!enabled(m)) return false;
        hovered = geometry(view, m.selection, x, y, scale, null);
        if (hovered == null) return false;
        original = preview = m.selection;
        active = hovered;
        displacement = 0;
        start = offset(view, x, y);
        if (!Double.isFinite(start)) { cancel(); return false; }
        return true;
    }

    private double offset(WorldOverlay view, int x, int y) {
        if (moveAxis != null) return moveAxis.offset(dragPivot,
                view.unproject(x,y,0), view.unproject(x,y,.9f));
        return PathAxes.Axis.values()[active.getAxis().ordinal()].offset(original.faceCenter(active),
                view.unproject(x, y, 0), view.unproject(x, y, .9f));
    }

    void drag(WorldOverlay view, int x, int y) {
        double delta = offset(view, x, y) - start;
        if (!Double.isFinite(delta)) return;
        int rounded = (int) Math.round(Math.max(-60000000, Math.min(60000000, delta)));
        if (rounded != displacement) {
            displacement = rounded;
            if (moveAxis == null) preview = original.resizeFace(active, displacement);
            else {
                int floor = moveAxis == PathAxes.Axis.Y ? 0 : -30000000;
                int ceiling = moveAxis == PathAxes.Axis.Y ? 255 : 29999999;
                int deltaBlocks = Math.max(floor - (int) moveAxis.component(new Vec3d(original.min)),
                        Math.min(ceiling - (int) moveAxis.component(new Vec3d(original.max)), displacement));
                preview = original.centeredAt(original.centerCell().add(new BlockPos(moveAxis.unit.scale(deltaBlocks))));
                if (movingPlacement != null) movingPlacement.origin = preview.min;
            }
        }
    }

    void release(EditorModel m) {
        if (moveAxis != null) {
            if (movingPlacement == null && original == m.selection && !preview.min.equals(original.min))
                m.centerSelection(preview.centerCell());
            movingPlacement = null; // Keep the staged position until the normal placement confirmation.
        } else if (active != null && original == m.selection && enabled(m)) m.resizeFace(active, displacement);
        cancel();
    }

    void draw(EditorScreen screen, Vec3d camera, double scale) {
        if (!enabled(screen.model) || screen.model.moveRegion) return;
        Box box = displayed(screen.model.selection);
        WorldOverlay view = screen.worldOverlay;
        hovered = geometry(view, box, org.lwjgl.input.Mouse.getX(), org.lwjgl.input.Mouse.getY(), scale, null);
        GlStateManager.disableDepth();
        geometry(view, box, 0, 0, scale, camera);
        GlStateManager.enableDepth();
    }

    /** Draw and hit-test the same projected shafts. Ignore handles pointing straight into the camera. */
    EnumFacing faceAt(EditorModel m,WorldOverlay view,int x,int y,double scale) {
        return enabled(m) && !m.moveRegion ? geometry(view,m.selection,x,y,scale,null) : null;
    }

    private EnumFacing geometry(WorldOverlay view, Box box, int x, int y, double scale, Vec3d camera) {
        EnumFacing closest = null;
        double best = 5 * scale;
        BufferBuilder buf = Tessellator.getInstance().getBuffer();
        if (camera != null) buf.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        for (EnumFacing face : EnumFacing.VALUES) {
            Vec3d center = box.faceCenter(face), p = view.project(center);
            if (p == null || p.z < 0 || p.z >= 1) continue;
            Vec3d side = view.unproject((int) Math.round(p.x + 24 * scale), (int) Math.round(p.y), (float) p.z);
            if (side == null) continue;
            double length = center.distanceTo(side);
            Vec3d direction = new Vec3d(face.getDirectionVec()), tip = center.add(direction.scale(length));
            Vec3d q = view.project(tip);
            if (q == null || q.z < 0 || q.z >= 1) continue;
            double dx = q.x - p.x, dy = q.y - p.y, squared = dx * dx + dy * dy;
            if (squared < 16 * scale * scale) continue;
            if (camera == null) {
                double t = Math.max(.2, Math.min(1, ((x - p.x) * dx + (y - p.y) * dy) / squared));
                double distance = Math.hypot(x - p.x - t * dx, y - p.y - t * dy);
                if (distance < best) { best = distance; closest = face; }
            } else {
                int axis = face.getAxis().ordinal();
                int color = face == active || face == hovered ? 0xffea96 : PathAxes.Axis.values()[axis].color;
                segment(buf, center, tip, camera, color);
                Vec3d neck = tip.subtract(direction.scale(length * .28));
                for (int i = 1; i < 3; i++) {
                    Vec3d wing = PathAxes.Axis.values()[(axis + i) % 3].unit.scale(length * .12);
                    segment(buf, neck.add(wing), tip, camera, color);
                    segment(buf, neck.subtract(wing), tip, camera, color);
                }
            }
        }
        if (camera != null) Tessellator.getInstance().draw();
        return closest;
    }

    private static void segment(BufferBuilder buf, Vec3d a, Vec3d b, Vec3d camera, int color) {
        PathOverlay.vertex(buf, a, camera, color);
        PathOverlay.vertex(buf, b, camera, color);
    }
}
