package dev.ksu.editor.tool;

import dev.ksu.editor.tool.BezierPath.Knot;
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

/** Geometry and inspector fields shared by tools that edit an ordered sequence of world points. */
public abstract class PathTool {
    public final IntRange width, height, depth;
    public final Choice snap;
    public final boolean tangents;

    protected PathTool(IntRange width, IntRange height, IntRange depth, Choice snap, boolean tangents) {
        this.width = width;
        this.height = height;
        this.depth = depth;
        this.snap = snap;
        this.tangents = tangents;
    }

    public abstract List<Vec3d> vertices(List<Knot> knots, boolean closed);
    public boolean editsNodes(ToolSettings settings) { return true; }
    public void checkNodeCount(long count, Limits limits) {}
    protected long centerLimit(Limits limits) { return 0; }
    protected void validatePath(List<Vec3d> path, Limits limits) {}

    public static double snapStep(ToolSettings settings) {
        switch (settings.get(settings.tool.path.snap)) {
            case "block": return 1;
            case "half": return .5;
            case "quarter": return .25;
            default: return 0;
        }
    }

    public final void visitBlocks(Collection<BlockPos> cells, ToolSettings settings, Box clip, Limits limits, Consumer<BlockPos> visit) {
        visitLayers(cells, settings.get(width), settings.get(height), settings.get(depth), clip, settings.tool, limits, visit);
    }

    public enum Problem { LIMIT, RANGE, EMPTY }

    public static final class Rejected extends IllegalArgumentException {
        public final Problem reason;
        public Rejected(Problem reason) { super(reason.name()); this.reason = reason; }
    }

    public static boolean inWorld(Vec3d p) {
        return p.x >= -30000000 && p.x < 30000000 && p.y >= 0 && p.y < 256 && p.z >= -30000000 && p.z < 30000000;
    }

    /** Notify on first visit so the preview and server can stop sampling as soon as necessary. */
    public final Set<BlockPos> sample(List<Vec3d> line, Limits limits, ObjIntConsumer<BlockPos> visit) {
        Set<BlockPos> result = new LinkedHashSet<>();
        if (line.isEmpty()) return result;
        validatePath(line, limits);
        long maximum = centerLimit(limits);
        for (Vec3d point : line) if (!inWorld(point)) throw new Rejected(Problem.RANGE);
        Vec3d a = line.get(0);
        addCenter(result, a, maximum, visit);
        for (int i = 1; i < line.size(); i++) {
            Vec3d b = line.get(i), delta = b.subtract(a);
            double span = Math.max(Math.abs(delta.x), Math.max(Math.abs(delta.y), Math.abs(delta.z)));
            if (maximum > 0 && span > maximum) throw new Rejected(Problem.LIMIT);
            long steps = Math.max(1L, (long) Math.ceil(span * 2));
            for (long j = 1; j < steps; j++) addCenter(result, a.add(delta.scale((double) j / steps)), maximum, visit);
            addCenter(result, b, maximum, visit);
            a = b;
        }
        return result;
    }

    private static void addCenter(Set<BlockPos> centers, Vec3d v, long maximum, ObjIntConsumer<BlockPos> visit) {
        BlockPos p = new BlockPos(v);
        if (p.getY() < 0 || p.getY() > 255) throw new Rejected(Problem.RANGE);
        if (!centers.add(p)) return;
        if (maximum > 0 && centers.size() > maximum) throw new Rejected(Problem.LIMIT);
        if (visit != null) visit.accept(p, centers.size());
    }

    final void visitLayers(Collection<BlockPos> centers, int width, int height, int depth, Box clip, Tool owner, Limits limits,
                                   Consumer<BlockPos> visit) {
        long maximumCenters = centerLimit(limits);
        if (!this.width.accepts(width) || width > limits.maximum(owner, this.width)
                || height > limits.maximum(owner, this.height) || !this.height.accepts(height)
                || depth > limits.maximum(owner, this.depth) || !this.depth.accepts(depth)
                || (maximumCenters > 0 && centers.size() > maximumCenters)) throw new Rejected(Problem.LIMIT);
        if (height == 0 && depth == 0) throw new Rejected(Problem.EMPTY);
        Sweep sweep = new Sweep(clip, limits, visit);
        for (BlockPos p : centers) sweep.add(p, width, height, depth);
    }

    static final class Sweep {
        final Box clip;
        final Limits limits;
        final Consumer<BlockPos> visit;
        long count;
        final Map<BlockPos, BitSet> columns = new LinkedHashMap<>();
        Sweep(Box clip, Limits limits, Consumer<BlockPos> visit) {
            this.clip = clip;
            this.limits = limits;
            this.visit = visit;
        }
        void add(BlockPos p, int width, int height, int depth) {
            int low = -(width - 1) / 2, high = width / 2;
            double middle = (low + high) * .5;
            long bot = (long) p.getY() - depth;
            long top = (long) p.getY() + height - 1;
            if (clip != null) {
                bot = Math.max(bot, clip.min.getY());
                top = Math.min(top, clip.max.getY());
            }
            if (bot > top) return;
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

}
