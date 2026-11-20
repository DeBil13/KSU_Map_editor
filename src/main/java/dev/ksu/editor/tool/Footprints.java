package dev.ksu.editor.tool;

import dev.ksu.editor.tool.shape.BrushShape;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.util.math.BlockPos;

/** Walk unique cells incrementally, so server checks run before the whole stroke is allocated. */
public final class Footprints {
    public static Set<BlockPos> line(BlockPos a, BlockPos b, int diameter) {
        Set<BlockPos> result = new LinkedHashSet<>();
        visitLine(a, b, diameter, null, result::add);
        return result;
    }

    public static boolean lineAllowed(BlockPos a, BlockPos b, Limits limits) {
        double max = limits.get(Limits.LINE);
        return max == 0 || a.distanceSq(b) <= max * max;
    }

    public static void visitLine(BlockPos a, BlockPos b, int diameter, Box clip, Consumer<BlockPos> visit) {
        visitLine(a, b, diameter, BrushShape.SPHERE, clip, visit);
    }

    public static void visitLine(BlockPos a, BlockPos b, int diameter, BrushShape shape, Box clip, Consumer<BlockPos> visit) {
        if (diameter < 1) throw new IllegalArgumentException("diameter");
        if (a.compareTo(b) > 0) { visitLine(b, a, diameter, shape, clip, visit); return; }
        int dx = b.getX() - a.getX(), dy = b.getY() - a.getY(), dz = b.getZ() - a.getZ();
        int steps = Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz)));
        Set<BlockPos> seen = new LinkedHashSet<>();
        for (int i = 0; i <= steps; i++) {
            double t = steps == 0 ? 0 : (double) i / steps;
            BlockPos p = a.add(Math.round(dx * t), Math.round(dy * t), Math.round(dz * t));
            shape.quick(p, diameter).columns(clip, (x, z, bottom, top) -> {
                for (long y = bottom; y <= top; y++) {
                    BlockPos cell = new BlockPos(x, (int) y, z);
                    if (seen.add(cell)) visit.accept(cell);
                }
            });
        }
    }

    private Footprints() {}
}
