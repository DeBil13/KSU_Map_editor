package dev.ksu.editor.client;
import dev.ksu.editor.tool.PathTool;

import dev.ksu.editor.tool.BezierPath;
import dev.ksu.editor.tool.BezierPath.Knot;
import dev.ksu.editor.tool.ToolParameter.IntRange;
import dev.ksu.editor.tool.ToolSettings;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import net.minecraft.util.math.Vec3d;

/** Session-local control points. A completed drag stores a single knot delta, regardless of frame count. */
final class PathDraft {
    private final List<Knot> points = new ArrayList<>();
    final List<Knot> knots = Collections.unmodifiableList(points);
    private final Deque<Change> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    int selected = -1;
    boolean closed;
    long revision;
    private int editing = -1, selectionBefore;
    private Knot before;
    private boolean extrusion, local;
    private ExtrusionHandle handle;
    private ToolSettings strokeSettings;
    private int startValue;
    private String previousGlobal;

    boolean canExtrude() { return selected >= 0 && points.size() >= 2; }
    boolean extruding() { return extrusion; }
    boolean localExtrusion() { return local; }
    ExtrusionHandle draggedHandle() { return handle; }

    void toggleExtrusion() {
        if (editing() || !canExtrude()) return;
        extrusion = !extrusion;
        revision++;
    }

    void toggleScope() {
        if (!extrusion || editing()) return;
        local = !local;
        revision++;
    }

    void selectKnot(int index) {
        if (editing() || selected == index) return;
        selected = index;
        revision++;
    }

    void beginExtrusion(ExtrusionHandle dimension, ToolSettings settings) {
        if (!extrusion || !canExtrude() || editing()) return;
        beginExisting(selected);
        handle = dimension;
        strokeSettings = settings;
        startValue = handle.value(settings, local ? before : null);
        previousGlobal = settings.preferred(handle.parameter(settings.tool.path));
    }

    void extrudeBy(int delta) {
        if (handle == null) return;
        IntRange parameter = handle.parameter(strokeSettings.tool.path);
        int value = Math.min(strokeSettings.maximum(parameter), parameter.clamp((long) startValue + delta));
        if (local) {
            Integer override = value == strokeSettings.get(parameter) ? null : Integer.valueOf(value);
            replace(value == startValue ? before : handle.set(before, override));
        } else if (value == startValue) strokeSettings.restore(parameter, previousGlobal);
        else strokeSettings.set(parameter, value);
    }

    private void finishGlobal() {
        ToolSettings settings = strokeSettings;
        IntRange parameter = handle.parameter(settings.tool.path);
        String old = previousGlobal, next = settings.preferred(parameter);
        if (!old.equals(next)) record(forward -> {
            settings.restore(parameter, forward ? next : old);
            revision++;
        });
    }

    private void endDrag() {
        editing = -1;
        before = null;
        handle = null;
        strokeSettings = null;
        previousGlobal = null;
    }

    Vec3d selectedPoint() { return selected < 0 ? null : points.get(selected).point; }

    void positionSelected(Vec3d point) {
        if (selected < 0 || editing()) return;
        beginExisting(selected);
        move(point);
        finish();
    }

    void sectionSelected(Integer width, Integer height, Integer depth) {
        if (selected < 0 || editing()) return;
        beginExisting(selected);
        replace(points.get(selected).section(width, height, depth));
        finish();
    }

    boolean editing() { return editing >= 0; }
    boolean hasHistory() { return !points.isEmpty() || !undo.isEmpty() || !redo.isEmpty(); }
    int historySize(boolean forward) { return (forward ? redo : undo).size(); }

    void beginNew(Vec3d p) {
        if (closed || editing()) return;
        selectionBefore = selected;
        before = null;
        editing = selected = points.size();
        points.add(new Knot(p));
        revision++;
    }

    void beginExisting(int index) {
        if (editing()) return;
        selectionBefore = selected;
        editing = selected = index;
        before = points.get(index);
    }

    void move(Vec3d point) {
        if (editing()) replace(points.get(editing).moved(point));
    }

    void handle(boolean outgoing, Vec3d endpoint, boolean linked) {
        if (!editing()) return;
        Vec3d p = points.get(editing).point, offset = endpoint.subtract(p);
        Vec3d opposite = linked ? offset.scale(-1) : BezierPath.handle(points, closed, editing, !outgoing).subtract(p);
        replace(points.get(editing).handles(outgoing ? opposite : offset, outgoing ? offset : opposite));
    }

    private void replace(Knot knot) {
        if (points.get(editing).equals(knot)) return;
        points.set(editing, knot);
        revision++;
    }

    void finish() {
        if (!editing()) return;
        if (handle != null && !local) finishGlobal();
        Knot after = points.get(editing);
        if (!after.equals(before)) record(new Edit(editing, before, after, closed, closed, selectionBefore, selected));
        endDrag();
    }

    void reorderSelected(int destination) {
        if (selected < 0 || editing()) return;
        beginExisting(selected);
        finishReorder(destination);
    }

    void finishReorder(int destination) {
        if (!editing()) return;
        if (destination < 0 || destination >= points.size() || destination == editing) {
            cancelDrag();
            return;
        }
        Edit move = new Edit(editing, destination, before, before, closed, closed, selectionBefore, destination);
        editing = -1;
        before = null;
        apply(move, true);
        record(move);
    }

    void cancelDrag() {
        if (!editing()) return;
        if (handle != null && !local) strokeSettings.restore(handle.parameter(strokeSettings.tool.path), previousGlobal);
        if (before == null) points.remove(editing);
        else points.set(editing, before);
        selected = selectionBefore;
        endDrag();
        revision++;
    }

    void setHandles(boolean automatic) {
        if (editing() || selected < 0) return;
        beginExisting(selected);
        Vec3d p = points.get(selected).point;
        replace(points.get(editing).handles(automatic ? null : Vec3d.ZERO, automatic ? null : Vec3d.ZERO));
        finish();
    }

    void insert(PathSegment segment,double fraction,ToolSettings settings) {
        if (editing() || fraction <= 0 || fraction >= 1 || points.get(segment.start) != segment.a
                || points.get(segment.end) != segment.b) return;
        Knot[] split = segment.split(fraction,settings);
        if (!PathTool.inWorld(split[1].point)) return;
        int index = segment.start+1, previous = selected;
        Change edit = forward -> {
            if (!forward) points.remove(index);
            points.set(segment.start,forward ? split[0] : segment.a);
            points.set(segment.end,forward ? split[2] : segment.b);
            if (forward) points.add(index,split[1]);
            selected = forward ? index : previous;
            revision++;
        };
        edit.replay(true);
        record(edit);
    }

    void remove() {
        if (selected < 0 || editing()) return;
        int i = selected;
        Edit edit = new Edit(i, points.get(i), null, closed, closed && points.size() > 3,
                i, Math.min(i, points.size() - 2));
        apply(edit, true);
        record(edit);
    }

    void toggleClosed() {
        if (points.size() < 3 || editing()) return;
        Edit edit = new Edit(-1, null, null, closed, !closed, selected, selected);
        apply(edit, true);
        record(edit);
    }

    void history(boolean forward) {
        if (editing()) { cancelDrag(); return; }
        Deque<Change> from = forward ? redo : undo;
        if (from.isEmpty()) return;
        Change edit = from.removeLast();
        edit.replay(forward);
        (forward ? undo : redo).addLast(edit);
    }

    private interface Change { void replay(boolean forward); }

    private void record(Edit edit) { record(forward -> apply(edit, forward)); }

    private void record(Change edit) {
        undo.addLast(edit);
        redo.clear();
    }

    private void apply(Edit edit, boolean forward) {
        if (edit.index != edit.destination) {
            int from = forward ? edit.index : edit.destination;
            int to = forward ? edit.destination : edit.index;
            points.add(to, points.remove(from));
        } else if (edit.index >= 0) {
            Knot from = forward ? edit.before : edit.after, to = forward ? edit.after : edit.before;
            if (from == null) points.add(edit.index, to);
            else if (to == null) points.remove(edit.index);
            else points.set(edit.index, to);
        }
        closed = forward ? edit.isClosed : edit.wasClosed;
        selected = forward ? edit.nextSelection : edit.previousSelection;
        if (!canExtrude()) extrusion = false;
        revision++;
    }

    void clear() {
        if (editing()) cancelDrag();
        points.clear();
        undo.clear();
        redo.clear();
        closed = extrusion = local = false;
        editing = selected = -1;
        before = null;
        revision++;
    }

    private static final class Edit {
        final int index, destination, previousSelection, nextSelection;
        final Knot before, after;
        final boolean wasClosed, isClosed;

        Edit(int index, Knot before, Knot after, boolean wasClosed, boolean isClosed, int previousSelection, int nextSelection) {
            this(index, index, before, after, wasClosed, isClosed, previousSelection, nextSelection);
        }

        Edit(int index, int destination, Knot before, Knot after, boolean wasClosed, boolean isClosed,
             int previousSelection, int nextSelection) {
            this.index = index;
            this.destination = destination;
            this.before = before;
            this.after = after;
            this.wasClosed = wasClosed;
            this.isClosed = isClosed;
            this.previousSelection = previousSelection;
            this.nextSelection = nextSelection;
        }
    }
}
