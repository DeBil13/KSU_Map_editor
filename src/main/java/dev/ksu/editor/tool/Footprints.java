package dev.ksu.editor.tool;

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
        if (diameter < 1) throw new IllegalArgumentException("diameter");
        if (a.compareTo(b) > 0) { visitLine(b, a, diameter, clip, visit); return; }
        int dx = b.getX() - a.getX(), dy = b.getY() - a.getY(), dz = b.getZ() - a.getZ();
        int steps = Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz)));
        int low = -(diameter - 1) / 2, high = diameter / 2;
        double mid = (low + high) * .5, radius2 = .25 * diameter * diameter;
        Set<BlockPos> seen = new LinkedHashSet<>();
        for (int i = 0; i <= steps; i++) {
            double t = steps == 0 ? 0 : (double) i / steps;
            BlockPos p = a.add(Math.round(dx * t), Math.round(dy * t), Math.round(dz * t));
            int x0 = clip == null ? low : Math.max(low, clip.min.getX() - p.getX());
            int x1 = clip == null ? high : Math.min(high, clip.max.getX() - p.getX());
            for (int x = x0; x <= x1; x++) {
                double yz2 = radius2 - (x - mid) * (x - mid);
                double ry = Math.sqrt(yz2);
                int y0 = (int) Math.ceil(mid - ry), y1 = (int) Math.floor(mid + ry);
                if (clip != null) { y0 = Math.max(y0, clip.min.getY() - p.getY()); y1 = Math.min(y1, clip.max.getY() - p.getY()); }
                for (int y = y0; y <= y1; y++) {
                    double rz = Math.sqrt(yz2 - (y - mid) * (y - mid));
                    int z0 = (int) Math.ceil(mid - rz), z1 = (int) Math.floor(mid + rz);
                    if (clip != null) { z0 = Math.max(z0, clip.min.getZ() - p.getZ()); z1 = Math.min(z1, clip.max.getZ() - p.getZ()); }
                    for (int z = z0; z <= z1; z++) {
                        BlockPos cell = p.add(x, y, z);
                        if (seen.add(cell)) visit.accept(cell);
                    }
                }
            }
        }
    }

    private Footprints() {}
}
