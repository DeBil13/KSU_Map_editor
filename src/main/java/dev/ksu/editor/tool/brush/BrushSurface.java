package dev.ksu.editor.tool.brush;

import dev.ksu.editor.tool.Limits;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/** Heights are sampled from the untouched world, including exposed floors below overhangs. */
final class BrushSurface {
    final World world;
    private final Consumer<BlockPos> read;
    private final int reach;
    private final java.util.function.Predicate<IBlockState> included;
    private final Map<BlockPos,Integer> heights = new HashMap<>();

    BrushSurface(World world, Limits limits, Consumer<BlockPos> read, java.util.function.Predicate<IBlockState> included) {
        this.included = included;
        this.world = world;
        this.read = read;
        this.reach = limits.bound(Limits.SEARCH, world.getHeight() - 1);
    }

    IBlockState state(BlockPos pos) { read.accept(pos); return world.getBlockState(pos); }

    static boolean ground(IBlockState state) {
        Material m = state.getMaterial();
        return m.isSolid() || m == Material.SNOW;
    }

    int height(BlockPos near) { return heights.computeIfAbsent(near, this::find); }

    private int find(BlockPos near) { return height(near, 0, 255); }

    int height(BlockPos near, int min, int max) {
        min = Math.max(0, min);
        max = Math.min(255, max);
        int search = Math.min(reach, Math.max(near.getY()-min, max-near.getY()));
        for (int d = 0; d <= search; d++) {
            BlockPos p = near.up(d);
            if (p.getY() >= min && p.getY() <= max && exposed(p)) return p.getY();
            if (d != 0) {
                p = near.down(d);
                if (p.getY() >= min && p.getY() <= max && exposed(p)) return p.getY();
            }
        }
        return -1;
    }

    private boolean exposed(BlockPos pos) {
        return terrainAt(pos) && (pos.getY() == 255 || !terrainAt(pos.up()));
    }

    boolean terrainAt(BlockPos pos) {
        IBlockState block = state(pos);
        return ground(block) && included.test(block);
    }

    double slope(BlockPos center) {
        int h = center.getY();
        int east = nearby(center.east(), h), west = nearby(center.west(), h);
        int north = nearby(center.north(), h), south = nearby(center.south(), h);
        return Math.toDegrees(Math.atan(Math.hypot((east-west)*.5, (north-south)*.5)));
    }

    int nearby(BlockPos pos, int fallback) {
        int value = height(pos);
        return value < 0 ? fallback : value;
    }
}
