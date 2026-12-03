package dev.ksu.editor.client;

import dev.ksu.editor.tool.BezierPath;
import dev.ksu.editor.tool.BezierPath.Knot;
import net.minecraft.util.math.Vec3d;
import org.junit.Test;
import static org.junit.Assert.*;

public class PathDraftTest {
    private static final Vec3d A = new Vec3d(1, 64, 1), B = new Vec3d(8, 64, 2), C = new Vec3d(12, 69, 8);

    private void add(PathDraft draft, Vec3d p) {
        draft.beginNew(p);
        draft.finish();
    }

    @Test public void dragIsOneUndoStepAndReopeningRestoresItsOriginalSeam() {
        PathDraft d = new PathDraft();
        add(d, A);
        add(d, B);
        add(d, C);
        d.toggleClosed();
        d.beginExisting(1);
        for (int i = 0; i < 100; i++) d.move(B.add(0, i, 0));
        d.finish();
        assertEquals(5, d.historySize(false));
        d.history(false);
        assertEquals(B, d.knots.get(1).point);
        assertTrue(d.closed);
        d.history(false);
        assertFalse(d.closed);
        d.history(true);
        assertTrue(d.closed);
        d.beginExisting(1);
        d.finish();
        d.remove();
        assertFalse(d.closed);
        assertEquals(2, d.knots.size());
        d.history(false);
        assertTrue(d.closed);
        assertEquals(B, d.knots.get(1).point);
        assertEquals(1, d.selected);
    }

    @Test public void linkedAndIndependentHandlesAndAutomaticResetAreUndoable() {
        PathDraft d = new PathDraft();
        add(d, A);
        add(d, B);
        add(d, C);
        d.beginExisting(1);
        d.handle(true, B.add(2, 3, 0), true);
        d.finish();
        assertEquals(new Vec3d(-2, -3, 0), d.knots.get(1).in);
        d.beginExisting(1);
        d.handle(false, B.add(0, 5, 2), false);
        d.finish();
        Knot manual = d.knots.get(1);
        assertEquals(new Vec3d(2, 3, 0), manual.out);
        assertEquals(new Vec3d(0, 5, 2), manual.in);
        d.setHandles(true);
        assertNull(d.knots.get(1).in);
        d.history(false);
        assertEquals(manual, d.knots.get(1));
        d.setHandles(false);
        assertEquals(B, BezierPath.handle(d.knots, false, 1, true));
        assertEquals(0, d.historySize(true));
    }

    @Test public void exactPositionPreservesHandleOffsetsAndUsesOneUndoStep() {
        PathDraft draft = new PathDraft();
        add(draft, A);
        draft.beginExisting(0);
        draft.handle(true, A.add(1, 0, 0), true);
        draft.finish();
        Knot old = draft.knots.get(0);
        Vec3d target = new Vec3d(-14.125, 255.875, 0);
        int history = draft.historySize(false);
        draft.positionSelected(target);
        draft.positionSelected(target);
        assertEquals(history + 1, draft.historySize(false));
        assertEquals(old.moved(target), draft.knots.get(0));
        draft.history(false);
        assertEquals(old, draft.knots.get(0));
        draft.history(true);
        assertEquals(target, draft.selectedPoint());
    }

    @Test public void sectionEditsAndResetsAreUndoableAndSurviveMovement() {
        PathDraft draft = new PathDraft();
        add(draft, A);
        draft.sectionSelected(null, 3, 0);
        draft.positionSelected(B);
        draft.setHandles(false);
        Knot local = draft.knots.get(0);
        assertNull(local.width);
        assertEquals(Integer.valueOf(3), local.height);
        assertEquals(Integer.valueOf(0), local.depth);
        draft.sectionSelected(null, null, null);
        assertFalse(draft.knots.get(0).local());
        draft.history(false);
        assertEquals(local, draft.knots.get(0));
        draft.history(true);
        assertFalse(draft.knots.get(0).local());
    }

    @Test public void reorderingAcrossTheSeamPreservesKnotsSelectionAndHistory() {
        PathDraft draft = new PathDraft();
        add(draft, A);
        add(draft, B);
        add(draft, C);
        draft.beginExisting(0);
        draft.handle(true, A.add(0, 2, 0), true);
        draft.finish();
        draft.sectionSelected(5, null, 2);
        draft.toggleClosed();
        Knot first = draft.knots.get(0);
        draft.beginExisting(1);
        draft.finish();
        int history = draft.historySize(false);
        draft.beginExisting(0);
        draft.finishReorder(2);
        assertSame(first, draft.knots.get(2));
        assertEquals(B, draft.knots.get(0).point);
        assertEquals(C, draft.knots.get(1).point);
        assertEquals(2, draft.selected);
        assertTrue(draft.closed);
        assertEquals(history + 1, draft.historySize(false));
        draft.history(false);
        assertSame(first, draft.knots.get(0));
        assertEquals(1, draft.selected);
        draft.history(true);
        assertSame(first, draft.knots.get(2));
        draft.beginExisting(2);
        draft.finishReorder(0);
        assertSame(first, draft.knots.get(0));
        assertTrue(draft.closed);
    }

    @Test public void droppingOutsideOrOnTheSameKnotLeavesTheOpenDraftUntouched() {
        PathDraft draft = new PathDraft();
        add(draft, A);
        add(draft, B);
        for (int target : new int[]{-1, 0, 2}) {
            draft.beginExisting(0);
            draft.finishReorder(target);
            assertEquals(2, draft.historySize(false));
            assertEquals(1, draft.selected);
            assertEquals(A, draft.knots.get(0).point);
            assertFalse(draft.closed);
            assertFalse(draft.editing());
        }
    }

    @Test public void axisDragsIgnoreTheOtherTwoCoordinatesAndSnapAcrossZero() {
        Vec3d knot = new Vec3d(-3.125, 64.625, -8.75);
        for (PathAxes.Axis a : PathAxes.Axis.values()) {
            Vec3d aligned = a.with(knot, PathAxes.snap(-1.09, .25));
            Vec3d towards = a == PathAxes.Axis.X ? new Vec3d(0, 0, 4) : new Vec3d(4, 0, 0);
            Vec3d near = aligned.add(towards);
            assertEquals(a.component(aligned) - a.component(knot), a.offset(knot, near, aligned), 1e-9);
            assertEquals(-1.0, a.component(aligned), 0);
            for (PathAxes.Axis other : PathAxes.Axis.values())
                if (other != a) assertEquals(other.component(knot), other.component(aligned), 0);
            assertTrue(Double.isNaN(a.offset(knot, near, near.add(a.unit))));
            assertTrue(Double.isNaN(a.offset(knot, near, near.add(towards))));
        }
        assertEquals(-.5, PathAxes.snap(-.01, 1), 0);
        assertEquals(.5, PathAxes.snap(0, 1), 0);
        assertEquals(-2.5, PathAxes.snap(-2.3, .5), 0);
        assertEquals(knot, PathAxes.snap(knot, 0));
    }

    @Test public void cancellingOrClickingAnExistingPointDoesNotRecordAnEdit() {
        PathDraft d = new PathDraft();
        add(d, A);
        d.beginNew(B);
        d.handle(true, C, true);
        d.cancelDrag();
        assertEquals(1, d.knots.size());
        assertEquals(0, d.selected);
        d.beginExisting(0);
        d.finish();
        assertEquals(1, d.historySize(false));
        d.beginExisting(0);
        d.move(B);
        d.cancelDrag();
        assertEquals(A, d.knots.get(0).point);
        d.history(false);
        assertTrue(d.knots.isEmpty());
        assertTrue(d.hasHistory());
        d.history(true);
        assertEquals(A, d.knots.get(0).point);
    }
}
