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
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/** A horizontal round nib swept along the curve, with a separate upward extrusion. */
public final class PenStroke {
    public static final IntRange PEN_WIDTH = new IntRange("pen_width", 1, Limits.MAX_DIAMETER, 1);
    public static final IntRange PEN_HEIGHT = new IntRange("pen_height", 1, 256, 1);
    public static final String LINKED = "linked", FREE = "free";
    public static final Choice PEN_HANDLES = new Choice("pen_handles", LINKED, LINKED, FREE);
    static final ToolParameter<?>[] OPTIONS = {PEN_HEIGHT, PEN_HANDLES, ToolParameters.ADJACENT};

    public enum Problem { LIMIT, RANGE }

    public static final class Rejected extends IllegalArgumentException {
        public final Problem reason;
        Rejected(Problem reason) { super(reason.name()); this.reason = reason; }
    }

    public static Set<BlockPos> centers(List<Vec3d> line) {
        Set<BlockPos> result = new LinkedHashSet<>();
        if (line.isEmpty()) return result;
        Vec3d a = line.get(0);
        addCenter(result, a);
        for (int i = 1; i < line.size(); i++) {
            Vec3d b = line.get(i), delta = b.subtract(a);
            double span = Math.max(Math.abs(delta.x), Math.max(Math.abs(delta.y), Math.abs(delta.z)));
            if (span > Limits.BLOCKS) throw new Rejected(Problem.LIMIT);
            int steps = Math.max(1, (int) Math.ceil(span * 2));
            for (int j = 1; j < steps; j++) addCenter(result, a.add(delta.scale((double) j / steps)));
            addCenter(result, b);
            a = b;
        }
        return result;
    }

    private static void addCenter(Set<BlockPos> centers, Vec3d v) {
        BlockPos p = new BlockPos(v);
        if (p.getY() < 0 || p.getY() > 255) throw new Rejected(Problem.RANGE);
        if (centers.add(p) && centers.size() > Limits.BLOCKS) throw new Rejected(Problem.LIMIT);
    }

    public static Set<BlockPos> blocks(Collection<BlockPos> centers, int width, int height, Box clip) {
        if (!PEN_WIDTH.accepts(width) || !PEN_HEIGHT.accepts(height)
                || centers.size() > Limits.BLOCKS) throw new Rejected(Problem.LIMIT);
        int low = -(width - 1) / 2, high = width / 2, count = 0;
        double middle = (low + high) * .5;
        Map<BlockPos, BitSet> columns = new LinkedHashMap<>();
        for (BlockPos p : centers) {
            int bot = p.getY(), top = bot + height - 1;
            if (clip != null) {
                bot = Math.max(bot, clip.min.getY());
                top = Math.min(top, clip.max.getY());
            }
            if (bot > top) continue;
            for (int x = low; x <= high; x++) for (int z = low; z <= high; z++) {
                double dx = x - middle, dz = z - middle;
                if (dx * dx + dz * dz > width * width * .25) continue;
                BlockPos column = new BlockPos(p.getX() + x, 0, p.getZ() + z);
                if (clip != null && (column.getX() < clip.min.getX() || column.getX() > clip.max.getX()
                        || column.getZ() < clip.min.getZ() || column.getZ() > clip.max.getZ())) continue;
                if (bot < 0 || top > 255) throw new Rejected(Problem.RANGE);
                BitSet ys = columns.computeIfAbsent(column, key -> new BitSet());
                int previous = ys.cardinality();
                ys.set(bot, top + 1);
                count += ys.cardinality() - previous;
                if (count > Limits.BLOCKS) throw new Rejected(Problem.LIMIT);
            }
        }
        Set<BlockPos> result = new LinkedHashSet<>();
        for (Map.Entry<BlockPos, BitSet> column : columns.entrySet()) {
            BitSet ys = column.getValue();
            for (int y = ys.nextSetBit(0); y >= 0; y = ys.nextSetBit(y + 1)) result.add(column.getKey().up(y));
        }
        return result;
    }

    private PenStroke() {}
}
