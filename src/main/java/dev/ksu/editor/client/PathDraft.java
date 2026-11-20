package dev.ksu.editor.client;

import dev.ksu.editor.tool.BezierPath;
import dev.ksu.editor.tool.BezierPath.Knot;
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
    private final Deque<Edit> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    int selected = -1;
    boolean closed;
    long revision;
    private int editing = -1, selectionBefore;
    private Knot before;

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
        Knot after = points.get(editing);
        if (!after.equals(before)) record(new Edit(editing, before, after, closed, closed, selectionBefore, selected));
        editing = -1;
        before = null;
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
        if (before == null) points.remove(editing);
        else points.set(editing, before);
        selected = selectionBefore;
        editing = -1;
        before = null;
        revision++;
    }

    void setHandles(boolean automatic) {
        if (editing() || selected < 0) return;
        beginExisting(selected);
        Vec3d p = points.get(selected).point;
        replace(points.get(editing).handles(automatic ? null : Vec3d.ZERO, automatic ? null : Vec3d.ZERO));
        finish();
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
        Deque<Edit> from = forward ? redo : undo;
        if (from.isEmpty()) return;
        Edit edit = from.removeLast();
        apply(edit, forward);
        (forward ? undo : redo).addLast(edit);
    }

    private void record(Edit edit) {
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
        revision++;
    }

    void clear() {
        points.clear();
        undo.clear();
        redo.clear();
        closed = false;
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
