package dev.ksu.editor.tool;

import dev.ksu.editor.tool.ToolParameter.Choice;
import dev.ksu.editor.tool.ToolParameter.IntRange;
import java.util.BitSet;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.ObjIntConsumer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/** A horizontal round nib swept along the curve, with independent extrusion above and below its path. */
public final class PenStroke {
    public static final IntRange PEN_WIDTH = new IntRange("pen_width", 1, 1);
    public static final IntRange PEN_HEIGHT = new IntRange("pen_height", 0, 1);
    public static final IntRange PEN_DEPTH = new IntRange("pen_depth", 0, 0);
    public static final String LINKED = "linked", FREE = "free";
    public static final Choice PEN_HANDLES = new Choice("pen_handles", LINKED, LINKED, FREE);
    public static final Choice PEN_SNAP = new Choice("pen_snap", "block", "block", "half", "quarter", FREE);
    static final ToolParameter<?>[] OPTIONS = {PEN_HEIGHT, PEN_DEPTH, PEN_SNAP, PEN_HANDLES, ToolParameters.ADJACENT};

    public static double snapStep(ToolSettings settings) {
        switch (settings.get(PEN_SNAP)) {
            case "block": return 1;
            case "half": return .5;
            case "quarter": return .25;
            default: return 0;
        }
    }

    public enum Problem { LIMIT, RANGE, EMPTY }

    public static final class Rejected extends IllegalArgumentException {
        public final Problem reason;
        Rejected(Problem reason) { super(reason.name()); this.reason = reason; }
    }

    public static boolean inWorld(Vec3d p) {
        return p.x >= -30000000 && p.x < 30000000 && p.y >= 0 && p.y < 256 && p.z >= -30000000 && p.z < 30000000;
    }

    public static Set<BlockPos> centers(List<Vec3d> line) {
        return centers(line, Limits.UNLIMITED);
    }

    public static Set<BlockPos> centers(List<Vec3d> line, Limits limits) {
        return centers(line, limits, null);
    }

    /** Notify on first visit so the preview and server can stop sampling as soon as necessary. */
    public static Set<BlockPos> centers(List<Vec3d> line, Limits limits, ObjIntConsumer<BlockPos> visit) {
        Set<BlockPos> result = new LinkedHashSet<>();
        if (line.isEmpty()) return result;
        for (Vec3d point : line) if (!inWorld(point)) throw new Rejected(Problem.RANGE);
        Vec3d a = line.get(0);
        addCenter(result, a, limits, visit);
        for (int i = 1; i < line.size(); i++) {
            Vec3d b = line.get(i), delta = b.subtract(a);
            double span = Math.max(Math.abs(delta.x), Math.max(Math.abs(delta.y), Math.abs(delta.z)));
            if (limits.get(Limits.CENTERS) > 0 && span > limits.get(Limits.CENTERS)) throw new Rejected(Problem.LIMIT);
            long steps = Math.max(1L, (long) Math.ceil(span * 2));
            for (long j = 1; j < steps; j++) addCenter(result, a.add(delta.scale((double) j / steps)), limits, visit);
            addCenter(result, b, limits, visit);
            a = b;
        }
        return result;
    }

    private static void addCenter(Set<BlockPos> centers, Vec3d v, Limits limits, ObjIntConsumer<BlockPos> visit) {
        BlockPos p = new BlockPos(v);
        if (p.getY() < 0 || p.getY() > 255) throw new Rejected(Problem.RANGE);
        if (!centers.add(p)) return;
        if (limits.exceeds(Limits.CENTERS, centers.size())) throw new Rejected(Problem.LIMIT);
        if (visit != null) visit.accept(p, centers.size());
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
        if (!PEN_WIDTH.accepts(width) || width > limits.maximum(Tool.PEN, PEN_WIDTH)
                || height > limits.maximum(Tool.PEN, PEN_HEIGHT) || !PEN_HEIGHT.accepts(height)
                || depth > limits.maximum(Tool.PEN, PEN_DEPTH) || !PEN_DEPTH.accepts(depth)
                || limits.exceeds(Limits.CENTERS, centers.size())) throw new Rejected(Problem.LIMIT);
        if (height == 0 && depth == 0) throw new Rejected(Problem.EMPTY);
        int low = -(width - 1) / 2, high = width / 2;
        long count = 0;
        double middle = (low + high) * .5;
        Map<BlockPos, BitSet> columns = new LinkedHashMap<>();
        for (BlockPos p : centers) {
            long bot = (long) p.getY() - depth;
            long top = (long) p.getY() + height - 1;
            if (clip != null) {
                bot = Math.max(bot, clip.min.getY());
                top = Math.min(top, clip.max.getY());
            }
            if (bot > top) continue;
            int x0 = clip == null ? low : Math.max(low, clip.min.getX() - p.getX());
            int x1 = clip == null ? high : Math.min(high, clip.max.getX() - p.getX());
            for (int x = x0; x <= x1; x++) {
                double dx = x - middle, half = Math.sqrt(.25 * width * width - dx * dx);
                int z0 = (int) Math.ceil(middle - half), z1 = (int) Math.floor(middle + half);
                if (clip != null) {
                    z0 = Math.max(z0, clip.min.getZ() - p.getZ());
                    z1 = Math.min(z1, clip.max.getZ() - p.getZ());
                }
                for (int z = z0; z <= z1; z++) {
                    if (bot < 0 || top > 255) throw new Rejected(Problem.RANGE);
                    BlockPos column = new BlockPos(p.getX() + x, 0, p.getZ() + z);
                    BitSet ys = columns.computeIfAbsent(column, key -> new BitSet());
                    for (int y = ys.nextClearBit((int) bot); y <= top; y = ys.nextClearBit(y + 1)) {
                        if (limits.exceeds(Limits.BLOCKS, ++count)) throw new Rejected(Problem.LIMIT);
                        visit.accept(column.up(y));
                    }
                    ys.set((int) bot, (int) top + 1);
                }
            }
        }
    }

    private PenStroke() {}
}
