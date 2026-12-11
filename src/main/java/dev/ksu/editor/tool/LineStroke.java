package dev.ksu.editor.tool;

import dev.ksu.editor.tool.ToolParameter.Choice;
import dev.ksu.editor.tool.ToolParameter.IntRange;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.math.Vec3d;

/** Straight segments meet at the exact authored knots. A closed path adds the return segment. */
public final class LineStroke extends PathTool {
    public static final Choice MODE = new Choice("line_mode", "nodes", "nodes", "quick");
    public static final IntRange HEIGHT = layers("line_height", 1);
    public static final IntRange DEPTH = layers("line_depth", 0);
    public static final Choice SNAP = new Choice("line_snap", "block", "block", "half", "quarter", "free") {
        @Override public boolean visible(ToolSettings settings) { return INSTANCE.editsNodes(settings); }
    };
    static final ToolParameter<?>[] OPTIONS = {MODE, HEIGHT, DEPTH, SNAP, ToolParameters.ADJACENT};
    public static final LineStroke INSTANCE = new LineStroke();

    private LineStroke() { super(ToolParameters.DIAMETER, HEIGHT, DEPTH, SNAP, false); }

    private static IntRange layers(String id, int initial) {
        return new IntRange(id, 0, initial) {
            @Override public boolean visible(ToolSettings settings) { return INSTANCE.editsNodes(settings); }
        };
    }

    @Override public boolean editsNodes(ToolSettings settings) { return "nodes".equals(settings.get(MODE)); }

    @Override public List<Vec3d> vertices(List<BezierPath.Knot> knots, boolean closed) {
        List<Vec3d> path = new ArrayList<>(knots.size());
        for (BezierPath.Knot knot : knots) path.add(knot.point);
        if (closed && path.size() >= 3) path.add(path.get(0));
        return path;
    }

    @Override public void checkNodeCount(long count, Limits limits) {
        if (limits.exceeds(Limits.LINE_NODES, count)) throw new Rejected(Problem.LIMIT);
    }

    @Override protected void validatePath(List<Vec3d> path, Limits limits) {
        long maximum = limits.get(Limits.LINE);
        if (maximum == 0) return;
        double length = 0;
        for (int i = 1; i < path.size(); i++) {
            length += path.get(i - 1).distanceTo(path.get(i));
            if (length > maximum) throw new Rejected(Problem.LIMIT);
        }
    }
}
