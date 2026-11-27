package dev.ksu.editor.client;

import dev.ksu.editor.tool.BezierPath;
import dev.ksu.editor.tool.BezierPath.Knot;
import dev.ksu.editor.tool.ToolSettings;
import java.util.List;
import net.minecraft.util.math.Vec3d;

/** One cubic split, shared by cursor picking and the atomic insertion edit. */
final class PathSegment {
    final int start, end;
    final boolean curved;
    final Knot a,b;
    private final Vec3d controlA, controlB, outerA, outerB;

    PathSegment(PathDraft draft,int i,boolean curved) {
        List<Knot> knots = draft.knots;
        start = i;
        end = (i+1)%knots.size();
        this.curved = curved;
        a = knots.get(start);
        b = knots.get(end);
        controlA = curved ? BezierPath.handle(knots,draft.closed,start,true) : a.point;
        controlB = curved ? BezierPath.handle(knots,draft.closed,end,false) : b.point;
        outerA = curved ? BezierPath.handle(knots,draft.closed,start,false).subtract(a.point) : null;
        outerB = curved ? BezierPath.handle(knots,draft.closed,end,true).subtract(b.point) : null;
    }
    private static Vec3d mix(Vec3d a,Vec3d b,double t) { return a.add(b.subtract(a).scale(t)); }

    Vec3d at(double t) {
        if (!curved) return mix(a.point,b.point,t);
        Vec3d mid = mix(controlA,controlB,t);
        return mix(mix(mix(a.point,controlA,t),mid,t),mix(mid,mix(controlB,b.point,t),t),t);
    }

    Knot[] split(double t,ToolSettings s) {
        Vec3d p = at(t);
        Knot left = a, middle = new Knot(p), right = b;
        if (curved) {
            Vec3d ab = mix(a.point,controlA,t), bc = mix(controlA,controlB,t), cd = mix(controlB,b.point,t);
            left = a.handles(outerA,ab.subtract(a.point));
            right = b.handles(cd.subtract(b.point),outerB);
            middle = middle.handles(mix(ab,bc,t).subtract(p),mix(bc,cd,t).subtract(p));
        }
        middle = middle.section(size(a.width,b.width,s.get(s.tool.path.width),t),
                size(a.height,b.height,s.get(s.tool.path.height),t),size(a.depth,b.depth,s.get(s.tool.path.depth),t));
        return new Knot[]{left,middle,right};
    }

    private static Integer size(Integer a,Integer b,int global,double t) {
        if (a == null && b == null) return null;
        int from = a == null ? global : a, to = b == null ? global : b;
        return (int)Math.round(from+(to-(double)from)*t);
    }
}
