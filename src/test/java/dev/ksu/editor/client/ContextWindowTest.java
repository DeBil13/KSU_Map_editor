package dev.ksu.editor.client;

import dev.ksu.editor.tool.Tool;
import dev.ksu.editor.tool.ToolSettings;
import net.minecraft.util.math.Vec3d;
import org.junit.Test;
import static org.junit.Assert.*;

public class ContextWindowTest {
    private static final class Window extends DeskDialog {
        int panelWidth() { return 120; }
        int panelHeight() { return 90; }
        void key(char ch,int code) {}
        void click(int x,int y,int button) {}
        String draw(int x,int y,int w,int h) { return ""; }
    }

    @Test public void anchorFlipsAtEdgesAndDragStopsOnRelease() {
        Window w = new Window();
        w.near(311,219,320,240);
        assertFalse(w.contains(311,219));
        assertTrue(w.contains(w.left,w.top));
        assertTrue(w.left+w.panelWidth() <= 320);
        w.press(w.left+5,w.top+3,0);
        w.drag(-50,-70,320,240);
        assertEquals(0,w.left);
        assertEquals(0,w.top);
        w.release();
        w.drag(90,90,320,240);
        assertEquals(0,w.left);
        w.near(1,1,320,240);
        assertTrue(w.left>1 && w.top>1);
    }

    @Test public void insertingIntoClosingCubicPreservesBothHalvesAndSupportsHistory() {
        PathDraft draft = new PathDraft();
        for (Vec3d p : new Vec3d[]{new Vec3d(-5,12,4),new Vec3d(6,18,4),new Vec3d(3,14,12)}) {
            draft.beginNew(p); draft.finish();
        }
        draft.toggleClosed();
        PathSegment original = new PathSegment(draft,2,true);
        double t = .36;
        draft.insert(original,t,new ToolSettings(Tool.PEN));
        assertEquals(3,draft.selected);
        assertEquals(4,draft.knots.size());
        PathSegment first = new PathSegment(draft,2,true), second = new PathSegment(draft,3,true);
        for (int i=0; i<=10; i++) {
            double u = i/10.0;
            assertEquals(0,first.at(u).distanceTo(original.at(t*u)),1e-8);
            assertEquals(0,second.at(u).distanceTo(original.at(t+(1-t)*u)),1e-8);
        }
        draft.history(false);
        assertEquals(3,draft.knots.size());
        assertSame(original.a,draft.knots.get(2));
        assertSame(original.b,draft.knots.get(0));
        draft.history(true);
        assertEquals(0,original.at(t).distanceTo(draft.knots.get(3).point),1e-8);
    }
}
