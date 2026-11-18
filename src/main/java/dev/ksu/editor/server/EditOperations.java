package dev.ksu.editor.server;

import dev.ksu.editor.network.EditRequest;
import dev.ksu.editor.network.EditorReply.Result;
import dev.ksu.editor.tool.*;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.block.Block;
import net.minecraft.block.BlockFalling;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

/** Server-side planners describe a change set. Validation, application and history are shared. */
final class EditOperations {
    private interface Planner {
        void plan(EntityPlayerMP player, Box clip, EditRequest r, ChangeSet changes);
    }
    private static final Map<Tool, Planner> PLANNERS = new EnumMap<>(Tool.class);
    static {
        PLANNERS.put(Tool.LINE, EditOperations::line);
        PLANNERS.put(Tool.RAISE, EditOperations::terrain);
        PLANNERS.put(Tool.LOWER, EditOperations::terrain);
        PLANNERS.put(Tool.LEVEL, EditOperations::terrain);
    }

    static ChangeSet plan(EntityPlayerMP player, Box clip, EditRequest r) {
        Planner planner = PLANNERS.get(r.tool);
        if (planner == null || r.mask == null || r.radius < 1 || r.radius > Limits.MAX_RADIUS
                || r.step < 1 || r.step > Limits.MAX_STEP || r.level < 0 || r.level > 255
                || r.diameter < 1 || r.diameter > Limits.MAX_DIAMETER)
            throw new EditFailure(Result.INVALID);
        if (r.mask != Mask.OFF && (r.maskBlock < 0 || r.maskBlock > 4095
                || Block.getIdFromBlock(Block.getBlockById(r.maskBlock)) != r.maskBlock))
            throw new EditFailure(Result.INVALID);
        ChangeSet changes = new ChangeSet();
        planner.plan(player, clip, r, changes);
        return changes;
    }

    private static void line(EntityPlayerMP player, Box clip, EditRequest r, ChangeSet out) {
        if (r.a.distanceSq(r.b) > Limits.MAX_LINE * Limits.MAX_LINE) throw new EditFailure(Result.LIMIT);
        WorldServer world = player.getServerWorld();
        IBlockState fill = Block.BLOCK_STATE_IDS.getByValue(r.material);
        if (fill == null || !canPlace(fill)
                || fill.getBlockHardness(world, r.a) < 0) throw new EditFailure(Result.MATERIAL);
        for (BlockPos p : Footprints.line(r.a, r.b, r.diameter)) {
            if (clip != null && !clip.contains(p)) continue;
            ChangeSet.checkLocation(player, p);
            IBlockState before = world.getBlockState(p);
            if (accepts(r, before)) out.add(player, clip, p, fill);
        }
    }

    private static boolean accepts(EditRequest r, IBlockState before) {
        return r.mask.accepts(Block.getIdFromBlock(before.getBlock()), r.maskBlock);
    }

    private static boolean canPlace(IBlockState state) {
        return state.isFullCube() && state.getMaterial().isSolid() && !state.getBlock().hasTileEntity(state)
                && !(state.getBlock() instanceof BlockFalling);
    }

    private static void terrain(EntityPlayerMP player, Box clip, EditRequest r, ChangeSet out) {
        for (int dx = -r.radius; dx <= r.radius; dx++) for (int dz = -r.radius; dz <= r.radius; dz++) {
            if (dx * dx + dz * dz > r.radius * r.radius) continue;
            BlockPos center = r.a.add(dx, 0, dz);
            if (clip != null && (center.getX() < clip.min.getX() || center.getX() > clip.max.getX()
                    || center.getZ() < clip.min.getZ() || center.getZ() > clip.max.getZ())) continue;
            ChangeSet.checkLocation(player, center);
            BlockPos top = surface(player.getServerWorld(), center);
            if (top == null) continue;
            IBlockState soil = player.world.getBlockState(top);
            if (!accepts(r, soil)) continue;
            int delta = r.tool == Tool.LEVEL ? Math.max(-Limits.LEVEL_STEP, Math.min(Limits.LEVEL_STEP, r.level - top.getY()))
                    : (r.tool == Tool.RAISE ? r.step : -r.step);
            shapeColumn(player, clip, out, top, soil, delta);
        }
    }

    // Nearest exposed solid surface to the clicked altitude, also usable on cave floors.
    private static BlockPos surface(WorldServer world, BlockPos center) {
        for (int d = 0; d <= Limits.SURFACE_SEARCH; d++) {
            BlockPos above = center.up(d);
            if (isSurface(world, above)) return above;
            BlockPos below = center.down(d);
            if (d > 0 && isSurface(world, below)) return below;
        }
        return null;
    }

    private static boolean isSurface(WorldServer world, BlockPos pos) {
        if (pos.getY() < 0 || pos.getY() >= world.getHeight()) return false;
        IBlockState ground = world.getBlockState(pos);
        return ground.getMaterial().isSolid() && !world.getBlockState(pos.up()).getMaterial().isSolid();
    }

    private static void shapeColumn(EntityPlayerMP player, Box clip, ChangeSet out,
                                    BlockPos top, IBlockState soil, int delta) {
        if (delta > 0 && (!canPlace(soil) || soil.getBlockHardness(player.world, top) < 0)) return;
        for (int i = 0; i < Math.abs(delta); i++) {
            BlockPos p = delta > 0 ? top.up(i + 1) : top.down(i);
            if (p.getY() < 0 || p.getY() >= player.world.getHeight()) break;
            IBlockState old = player.world.getBlockState(p);
            if (delta > 0 && old.getMaterial().isSolid() || delta < 0 && !old.getMaterial().isSolid()) break;
            out.add(player, clip, p, delta > 0 ? soil : Blocks.AIR.getDefaultState());
        }
    }

    private EditOperations() {}
}
