package dev.ksu.editor.tool;

import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.util.math.BlockPos;

/** Grid geometry shared by server operations and client previews. */
public final class Footprints {
    public static Set<BlockPos> line(BlockPos a, BlockPos b, int diameter) {
        if (diameter < 1 || diameter > Limits.MAX_DIAMETER || a.distanceSq(b) > Limits.MAX_LINE * Limits.MAX_LINE)
            throw new IllegalArgumentException("Line outside supported dimensions");
        // Canonical direction also fixes rounding ties when the two clicks are reversed.
        if (a.compareTo(b) > 0) return line(b, a, diameter);
        int dx = b.getX() - a.getX(), dy = b.getY() - a.getY(), dz = b.getZ() - a.getZ();
        int steps = Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz)));
        Set<BlockPos> points = new LinkedHashSet<>();
        Set<BlockPos> nib = nib(diameter);
        for (int i = 0; i <= steps; i++) {
            double t = steps == 0 ? 0 : (double) i / steps;
            BlockPos center = a.add(Math.round(dx * t), Math.round(dy * t), Math.round(dz * t));
            for (BlockPos offset : nib) points.add(center.add(offset));
        }
        return points;
    }

    private static Set<BlockPos> nib(int d) {
        Set<BlockPos> offsets = new LinkedHashSet<>();
        int low = -(d - 1) / 2, high = d / 2;
        double c = (low + high) / 2.0, radius2 = d * d / 4.0;
        for (int x = low; x <= high; x++) for (int y = low; y <= high; y++) for (int z = low; z <= high; z++) {
            double dx = x - c, dy = y - c, dz = z - c;
            if (dx * dx + dy * dy + dz * dz <= radius2) offsets.add(new BlockPos(x, y, z));
        }
        return offsets;
    }

    private Footprints() {}
}
