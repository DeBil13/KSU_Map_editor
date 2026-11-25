package dev.ksu.editor.client;

import dev.ksu.editor.tool.Box;
import dev.ksu.editor.tool.Tool;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.opengl.GL11;

/** All six handles are anchored to the current faces, including during a drag. */
final class SelectionHandles {
    private EnumFacing hovered, active;
    private Box original, preview;
    private double start;
    private int displacement;

    boolean dragging() { return active != null; }
    Box displayed(Box selection) { return dragging() ? preview : selection; }

    boolean cancel() {
        boolean captured = dragging();
        active = hovered = null;
        original = preview = null;
        return captured;
    }

    private boolean enabled(EditorModel m) {
        return m.tool == Tool.SELECT && m.selection != null && !m.pending && m.anchor == null
                && m.pick == EditorModel.Pick.NONE && m.placement == null;
    }

    boolean begin(EditorModel m, WorldOverlay view, int x, int y, double scale) {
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
        return PathAxes.Axis.values()[active.getAxis().ordinal()].offset(original.faceCenter(active),
                view.unproject(x, y, 0), view.unproject(x, y, .9f));
    }

    void drag(WorldOverlay view, int x, int y) {
        double delta = offset(view, x, y) - start;
        if (!Double.isFinite(delta)) return;
        int rounded = (int) Math.round(Math.max(-60000000, Math.min(60000000, delta)));
        if (rounded != displacement) {
            displacement = rounded;
            preview = original.resizeFace(active, displacement);
        }
    }

    void release(EditorModel m) {
        if (dragging() && original == m.selection && enabled(m)) m.resizeFace(active, displacement);
        cancel();
    }

    void draw(EditorScreen screen, Vec3d camera, double scale) {
        if (!enabled(screen.model)) { cancel(); return; }
        Box box = displayed(screen.model.selection);
        WorldOverlay view = screen.worldOverlay;
        hovered = geometry(view, box, org.lwjgl.input.Mouse.getX(), org.lwjgl.input.Mouse.getY(), scale, null);
        GlStateManager.disableDepth();
        geometry(view, box, 0, 0, scale, camera);
        GlStateManager.enableDepth();
    }

    /** Draw and hit-test the same projected shafts. Ignore handles pointing straight into the camera. */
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
