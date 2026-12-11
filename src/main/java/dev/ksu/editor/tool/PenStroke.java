package dev.ksu.editor.tool;

import dev.ksu.editor.tool.shape.BrushShape;
import dev.ksu.editor.tool.ToolParameter.Choice;
import dev.ksu.editor.tool.ToolParameter.IntRange;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.ObjIntConsumer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/** A horizontal round nib swept along the curve, with independent extrusion above and below its path. */
public final class PenStroke extends PathTool {
    public static final IntRange PEN_WIDTH = new IntRange("pen_width", 1, 1);
    public static final IntRange PEN_HEIGHT = new IntRange("pen_height", 0, 1);
    public static final IntRange PEN_DEPTH = new IntRange("pen_depth", 0, 0);
    public static final String LINKED = "linked", FREE = "free";
    public static final Choice PEN_HANDLES = new Choice("pen_handles", LINKED, LINKED, FREE);
    public static final Choice PEN_SNAP = new Choice("pen_snap", "block", "block", "half", "quarter", FREE);
    static final ToolParameter<?>[] OPTIONS = {PEN_HEIGHT, PEN_DEPTH, PEN_SNAP, PEN_HANDLES, ToolParameters.ADJACENT};

    public static final PenStroke INSTANCE = new PenStroke();

    private PenStroke() { super(PEN_WIDTH, PEN_HEIGHT, PEN_DEPTH, PEN_SNAP, true); }

    @Override public List<Vec3d> vertices(List<BezierPath.Knot> knots, boolean closed) {
        return BezierPath.flatten(knots, closed);
    }

    @Override protected long centerLimit(Limits limits) { return limits.get(Limits.CENTERS); }

    public static Set<BlockPos> centers(List<Vec3d> line) {
        return centers(line, Limits.UNLIMITED);
    }

    public static Set<BlockPos> centers(List<Vec3d> line, Limits limits) {
        return centers(line, limits, null);
    }

    public static Set<BlockPos> centers(List<Vec3d> line, Limits limits, ObjIntConsumer<BlockPos> visit) {
        return INSTANCE.sample(line, limits, visit);
    }

    public static Set<BlockPos> blocks(Collection<BlockPos> centers, int width, int height, Box clip) {
        return blocks(centers, width, height, clip, Limits.UNLIMITED);
    }

    public static Set<BlockPos> blocks(Collection<BlockPos> centers, int width, int height, Box clip, Limits limits) {
        return blocks(centers, width, height, 0, clip, limits);
    }

    public static Set<BlockPos> blocks(Collection<BlockPos> centers, int width, int height, int depth, Box clip, Limits limits) {
        Set<BlockPos> result = new LinkedHashSet<>();
        visitBlocks(centers, width, height, depth, clip, limits, result::add);
        return result;
    }

    public static void visitBlocks(Collection<BlockPos> centers, int width, int height, Box clip, Limits limits,
                                   Consumer<BlockPos> visit) {
        visitBlocks(centers, width, height, 0, clip, limits, visit);
    }

    public static void visitBlocks(Collection<BlockPos> centers, int width, int height, int depth, Box clip, Limits limits,
                                   Consumer<BlockPos> visit) {
        INSTANCE.visitLayers(centers, width, height, depth, clip, Tool.PEN, limits, BrushShape.CYLINDER, visit);
    }
}
