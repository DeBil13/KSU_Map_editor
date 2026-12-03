package dev.ksu.editor.client;

import dev.ksu.editor.tool.*;
import dev.ksu.editor.tool.BezierPath.Knot;
import java.util.Arrays;
import java.util.Collections;
import net.minecraft.util.math.Vec3d;
import org.junit.Test;
import static org.junit.Assert.*;

public class ExtrusionTest {
    private void add(PathDraft draft, int x) {
        draft.beginNew(new Vec3d(x, 64, 0));
        draft.finish();
    }

    @Test public void twoKnotsUnlockModeAndRemovingTheSecondRestoresCoordinateHandles() {
        PathDraft draft = new PathDraft();
        draft.toggleExtrusion();
        assertFalse(draft.extruding());
        add(draft, 0);
        draft.toggleExtrusion();
        assertFalse(draft.extruding());
        add(draft, 3);
        draft.toggleExtrusion();
        assertTrue(draft.extruding());
        draft.remove();
        assertFalse(draft.extruding());
        draft.history(false);
        assertTrue(draft.canExtrude());
        assertFalse(draft.extruding());
    }

    @Test public void globalAndLocalDragsPreservePositionsTangentsInheritanceAndUndo() {
        for (Tool tool : Arrays.asList(Tool.PEN, Tool.LINE)) {
            ToolSettings s = new ToolSettings(tool);
            PathDraft draft = new PathDraft();
            add(draft, 0);
            add(draft, 4);
            draft.setHandles(false);
            Knot original = draft.knots.get(1);
            draft.toggleExtrusion();
            int history = draft.historySize(false);
            for (ExtrusionHandle h : ExtrusionHandle.values()) {
                int start = h.value(s, null);
                draft.beginExtrusion(h, s);
                draft.extrudeBy(2);
                draft.extrudeBy(3);
                assertEquals(start + 3, h.value(s, null));
                draft.finish();
                assertEquals(++history, draft.historySize(false));
                assertSame(original, draft.knots.get(1));
                draft.history(false);
                assertEquals(start, h.value(s, null));
                draft.history(true);
                assertEquals(start + 3, h.value(s, null));
            }
            draft.toggleScope();
            draft.beginExtrusion(ExtrusionHandle.HEIGHT, s);
            draft.extrudeBy(2);
            draft.finish();
            Knot local = draft.knots.get(1);
            assertEquals(Integer.valueOf(6), local.height);
            assertNull(local.width);
            assertNull(local.depth);
            assertEquals(original.point, local.point);
            assertEquals(original.in, local.in);
            assertFalse(draft.knots.get(0).local());
            draft.beginExtrusion(ExtrusionHandle.HEIGHT, s);
            draft.extrudeBy(-2);
            draft.finish();
            assertNull(draft.knots.get(1).height);
            draft.history(false);
            assertEquals(local, draft.knots.get(1));
            draft.beginExtrusion(ExtrusionHandle.DEPTH, s);
            draft.extrudeBy(8);
            draft.cancelDrag();
            assertEquals(local, draft.knots.get(1));
        }
    }

    @Test public void cancelledOrZeroDragsPreservePreferenceAboveTheCurrentServerLimit() {
        Tool tool = Tool.PEN;
        ToolSettings s = new ToolSettings(tool, new Limits(Collections.singletonMap("tools.pen.width", 5L)));
        s.restore(tool.path.width, "12");
        PathDraft d = new PathDraft();
        add(d, 0); add(d, 2);
        d.toggleExtrusion();
        d.beginExtrusion(ExtrusionHandle.WIDTH, s);
        d.extrudeBy(Integer.MAX_VALUE);
        d.finish();
        assertEquals("12", s.preferred(tool.path.width));
        assertEquals(2, d.historySize(false));
        d.beginExtrusion(ExtrusionHandle.WIDTH, s);
        d.extrudeBy(Integer.MIN_VALUE);
        assertEquals(Integer.valueOf(1), s.get(tool.path.width));
        d.cancelDrag();
        assertEquals("12", s.preferred(tool.path.width));
        assertEquals(2, d.historySize(false));
    }

    @Test public void arrowPickingReservesTheCenterAndUsesSignedDragDistances() {
        assertNull(ExtrusionGizmo.hit(0, 0));
        assertNull(ExtrusionGizmo.hit(20, -20));
        for (ExtrusionHandle h : ExtrusionHandle.values()) {
            assertSame(h, ExtrusionGizmo.hit(h.dx * 25, h.dy * 25));
            assertEquals(3, ExtrusionGizmo.delta(h, h.dx * 18, h.dy * 18));
            assertEquals(-3, ExtrusionGizmo.delta(h, -h.dx * 18, -h.dy * 18));
        }
    }
}
