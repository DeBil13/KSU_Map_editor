package dev.ksu.editor.tool;

import dev.ksu.editor.tool.shape.BrushShape;
import dev.ksu.editor.tool.shape.ShapeVolume;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import static dev.ksu.editor.tool.ToolParameters.*;

/** Surface edits are planned identically by the terrain preview and the server. */
public final class TerrainStroke {
    public static void visit(World world, ToolSettings settings, Limits limits, BlockPos anchor, Box clip,
                             Mask mask, java.util.Set<Integer> maskBlocks, Consumer<BlockPos> check, BiConsumer<BlockPos, IBlockState> change) {
        int radius = settings.get(RADIUS);
        boolean legacy = settings.get(BrushShape.PARAMETER).equals("default");
        BrushShape shape = BrushShape.of(settings);
        ShapeVolume stamp = shape.terrain(anchor, radius);
        boolean level = settings.tool == Tool.LEVEL;
        if (!settings.ready()) return;
        int target = level && FIXED.equals(settings.get(HEIGHT_SOURCE)) ? settings.get(HEIGHT) : anchor.getY();
        int step = level ? 0 : settings.get(STEP) * (settings.tool == Tool.LOWER ? -1 : 1);
        int maxChange = limits.bound(Limits.LEVEL_STEP, world.getHeight());
        int search = limits.bound(Limits.SEARCH, world.getHeight() - 1);
        stamp.columns(clip, false, (x, z, bottom, top) -> {
            long dx = (long) x - anchor.getX(), dz = (long) z - anchor.getZ();
            if (legacy && dx * dx + dz * dz > (long) radius * radius) return;
            BlockPos center = new BlockPos(x, anchor.getY(), z);
            check.accept(center);
            BlockPos surface = surface(world, center, search);
            if (surface == null) return;
            IBlockState soil = world.getBlockState(surface);
            if (!mask.accepts(Block.getIdFromBlock(soil.getBlock()), maskBlocks)) return;
            int delta = level ? Math.max(-maxChange, Math.min(maxChange, target - surface.getY())) : step;
            if (!limits.blocks.material(soil)) return;
            long layers = Math.abs(delta);
            if (!legacy) layers = Math.min(layers, top - anchor.getY() + 1);
            for (int i = 0; i < layers; i++) {
                BlockPos pos = delta > 0 ? surface.up(i + 1) : surface.down(i);
                if (pos.getY() < 0 || pos.getY() >= world.getHeight()) break;
                if (world.getBlockState(pos).getMaterial().isSolid() == (delta > 0)) break;
                if (settings.get(FILL_ONLY) && !world.isAirBlock(pos)) continue;
                if (clip == null || clip.contains(pos)) change.accept(pos, delta > 0 ? soil : Blocks.AIR.getDefaultState());
            }
        });
    }

    // Nearest exposed solid surface to the clicked altitude, also usable on cave floors.
    private static BlockPos surface(World world, BlockPos center, int search) {
        for (int d = 0; d <= search; d++) {
            BlockPos above = center.up(d);
            if (isSurface(world, above)) return above;
            BlockPos below = center.down(d);
            if (d > 0 && isSurface(world, below)) return below;
        }
        return null;
    }

    private static boolean isSurface(World world, BlockPos pos) {
        if (pos.getY() < 0 || pos.getY() >= world.getHeight()) return false;
        IBlockState ground = world.getBlockState(pos);
        return ground.getMaterial().isSolid() && !world.getBlockState(pos.up()).getMaterial().isSolid();
    }

    private TerrainStroke() {}
}
