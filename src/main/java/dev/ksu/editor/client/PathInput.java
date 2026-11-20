package dev.ksu.editor.client;

import dev.ksu.editor.tool.BezierPath;
import dev.ksu.editor.tool.PenStroke;
import dev.ksu.editor.tool.PathTool;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;

/** Captures a knot, tangent or world axis until the edit gesture ends. */
final class PathInput {
    private enum Part { POINT, IN, OUT }
    private final EditorModel model;
    private final WorldOverlay view;
    private Part part;
    private KeyBinding capture = EditorKeys.APPLY;
    private PathAxes.Axis axis;
    private double grabOffset, grid;

    private Vec3d base, planeNormal, firstIntersection;
    private int startX, startY;
    private double threshold;
    private boolean dragged, closeOnClick;

    PathInput(EditorModel model, WorldOverlay view) { this.model = model; this.view = view; }

    PathAxes.Axis activeAxis() { return model.editingPath() ? axis : null; }

    boolean held() { return GameSettings.isKeyDown(capture); }
    boolean releasedBy(int code) { return code == capture.getKeyCode(); }

    void press(int x, int y, double guiScale, RayTraceResult hit, boolean extend) {
        PathDraft d = model.draft();
        if (model.pending || d.editing()) return;
        Minecraft mc = Minecraft.getMinecraft();
        Vec3d near = view.unproject(mc.displayWidth / 2, mc.displayHeight / 2, 0);
        Vec3d far = view.unproject(mc.displayWidth / 2, mc.displayHeight / 2, .9f);
        if (near == null || far == null) return;
        planeNormal = far.subtract(near).normalize();
        Target picked = target(x, y, 6 * guiScale);
        if (extend && picked != null) return;
        capture = extend ? EditorKeys.PATH_EXTEND : EditorKeys.APPLY;
        axis = null;
        grid = PathTool.snapStep(model.settings());
        startX = x;
        startY = y;
        threshold = 2.5 * guiScale;
        dragged = closeOnClick = false;
        firstIntersection = null;
        if (picked == null && d.selected >= 0) {
            view.axes.update(view, d.selectedPoint(), guiScale);
            axis = view.axes.pick(x, y);
            if (axis != null) {
                base = d.selectedPoint();
                double offset = axisOffset(x, y);
                if (!Double.isFinite(offset)) return;
                if (extend) {
                    if (d.closed) { model.note("ksu.pen.reopen"); return; }
                    grabOffset = 0;
                    d.beginNew(onAxis(offset));
                } else {
                    grabOffset = offset;
                    d.beginExisting(d.selected);
                }
                return;
            }
        }
        if (extend) return;
        boolean adding = picked == null;
        if (adding && d.closed) { model.note("ksu.pen.reopen"); return; }
        if (adding) {
            BlockPos pos = model.target(hit);
            if (pos == null) {
                // Empty sky: use the depth of the previous knot, or a plane eight blocks ahead.
                Vec3d reference = d.knots.isEmpty() ? near.add(planeNormal.scale(8)) : d.knots.get(d.knots.size() - 1).point;
                Vec3d air = intersect(x, y, reference);
                if (air == null) air = intersect(x, y, near.add(planeNormal.scale(8)));
                if (air == null) return;
                pos = new BlockPos(air);
            }
            base = new Vec3d(pos).add(.5, .5, .5);
            part = model.tool.path.tangents ? Part.OUT : Part.POINT;
        } else {
            base = picked.point;
            part = picked.part;
            if (model.tool.path.tangents && part == Part.POINT && GuiScreen.isAltKeyDown()) part = GuiScreen.isShiftKeyDown() ? Part.IN : Part.OUT;
        }
        firstIntersection = intersect(x, y, base);
        if (firstIntersection == null) return;
        closeOnClick = !adding && part == Part.POINT && picked.index == 0 && !d.closed && d.knots.size() >= 3;
        if (adding) d.beginNew(base);
        else d.beginExisting(picked.index);
    }

    private double axisOffset(int x, int y) {
        return axis.offset(base, view.unproject(x, y, 0), view.unproject(x, y, .9f));
    }

    private Vec3d onAxis(double offset) {
        return axis.with(base, PathAxes.snap(axis.component(base) + offset - grabOffset, grid));
    }

    private Vec3d intersect(int x, int y, Vec3d through) {
        Vec3d near = view.unproject(x, y, 0), far = view.unproject(x, y, .9f);
        if (near == null || far == null) return null;
        Vec3d ray = far.subtract(near);
        double denominator = planeNormal.dotProduct(ray);
        if (Math.abs(denominator) < 1e-8) return null;
        double t = through.subtract(near).dotProduct(planeNormal) / denominator;
        return t >= 0 && Double.isFinite(t) ? near.add(ray.scale(t)) : null;
    }

    void drag(int x, int y) {
        if (!model.editingPath()) return;
        if (!dragged && Math.hypot(x - startX, y - startY) < threshold) return;
        if (axis != null) {
            double offset = axisOffset(x, y);
            if (Double.isFinite(offset)) {
                dragged = true;
                model.draft().move(onAxis(offset));
            }
            return;
        }
        if (firstIntersection == null) return;
        Vec3d now = intersect(x, y, base);
        if (now == null) return;
        dragged = true;
        Vec3d destination = base.add(now.subtract(firstIntersection));
        if (part == Part.POINT) model.draft().move(PathAxes.snap(destination, grid));
        else model.draft().handle(part == Part.OUT, destination,
                PenStroke.LINKED.equals(model.settings().get(PenStroke.PEN_HANDLES)));
    }

    void release(int x, int y) {
        if (!model.editingPath()) return;
        drag(x, y);
        model.draft().finish();
        if (closeOnClick && !dragged) model.draft().toggleClosed();
    }

    private Target target(int x, int y, double radius) {
        PathDraft d = model.draft();
        Target best = null;
        for (int i = 0; i < d.knots.size(); i++)
            best = nearest(best, i, Part.POINT, d.knots.get(i).point, x, y, radius);
        if (model.tool.path.tangents && d.selected >= 0) {
            best = nearest(best, d.selected, Part.IN, BezierPath.handle(d.knots, d.closed, d.selected, false), x, y, radius);
            best = nearest(best, d.selected, Part.OUT, BezierPath.handle(d.knots, d.closed, d.selected, true), x, y, radius);
        }
        return best;
    }

    private Target nearest(Target best, int index, Part part, Vec3d point, int x, int y, double radius) {
        Vec3d pixel = view.project(point);
        if (pixel == null || pixel.z < 0 || pixel.z >= 1) return best;
        double distance = Math.hypot(pixel.x - x, pixel.y - y);
        if (distance > radius) return best;
        if (best != null && (distance > best.distance || (distance == best.distance && pixel.z >= best.depth))) return best;
        return new Target(index, part, point, distance, pixel.z);
    }

    private static final class Target {
        final int index;
        final Part part;
        final Vec3d point;
        final double distance, depth;
        Target(int index, Part part, Vec3d point, double distance, double depth) {
            this.index = index; this.part = part; this.point = point; this.distance = distance; this.depth = depth;
        }
    }
}
