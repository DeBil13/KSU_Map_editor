package dev.ksu.editor.server;

import dev.ksu.editor.network.EditRequest;
import dev.ksu.editor.network.EditorReply.Result;
import dev.ksu.editor.tool.*;
import static dev.ksu.editor.tool.ToolParameters.*;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.block.Block;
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
        PLANNERS.put(Tool.PEN, EditOperations::pen);
        PLANNERS.put(Tool.LINE, EditOperations::line);
        PLANNERS.put(Tool.RAISE, EditOperations::terrain);
        PLANNERS.put(Tool.LOWER, EditOperations::terrain);
        PLANNERS.put(Tool.LEVEL, EditOperations::terrain);
    }

    static ChangeSet plan(EntityPlayerMP player, Box clip, EditRequest r) {
        Planner planner = PLANNERS.get(r.settings.tool);
        if (planner == null || r.mask == null || !r.settings.ready()) throw new EditFailure(Result.INVALID);
        if (r.mask != Mask.OFF && (r.maskBlock < 0 || r.maskBlock > 4095
                || Block.getIdFromBlock(Block.getBlockById(r.maskBlock)) != r.maskBlock))
            throw new EditFailure(Result.INVALID);
        ChangeSet changes = new ChangeSet();
        planner.plan(player, clip, r, changes);
        return changes;
    }

    private static void line(EntityPlayerMP player, Box clip, EditRequest r, ChangeSet out) {
        if (r.a.distanceSq(r.b) > Limits.MAX_LINE * Limits.MAX_LINE) throw new EditFailure(Result.LIMIT);
        place(player, clip, r, out, Footprints.line(r.a, r.b, r.settings.get(DIAMETER)));
    }

    private static void pen(EntityPlayerMP player, Box clip, EditRequest r, ChangeSet out) {
        if (r.penCenters.isEmpty() || r.penCenters.size() > Limits.BLOCKS) throw new EditFailure(Result.INVALID);
        for (BlockPos center : r.penCenters) ChangeSet.checkLocation(player, center);
        try {
            place(player, clip, r, out, PenStroke.blocks(r.penCenters, r.settings.get(PenStroke.PEN_WIDTH), r.settings.get(PenStroke.PEN_HEIGHT), clip));
        } catch (PenStroke.Rejected shape) {
            throw new EditFailure(shape.reason == PenStroke.Problem.RANGE ? Result.RANGE : Result.LIMIT);
        }
    }

    private static void place(EntityPlayerMP player, Box clip, EditRequest r, ChangeSet out, Iterable<BlockPos> positions) {
        WorldServer world = player.getServerWorld();
        IBlockState fill = Block.BLOCK_STATE_IDS.getByValue(r.material);
        if (!LineMaterial.canPlace(fill, world, r.a)) throw new EditFailure(Result.MATERIAL);
        for (BlockPos p : positions) {
            if (clip != null && !clip.contains(p)) continue;
            ChangeSet.checkLocation(player, p);
            IBlockState before = world.getBlockState(p);
            if (accepts(r, before)) out.add(player, clip, p, fill);
        }
    }

    private static boolean accepts(EditRequest r, IBlockState before) {
        return r.mask.accepts(Block.getIdFromBlock(before.getBlock()), r.maskBlock);
    }

    private static void terrain(EntityPlayerMP player, Box clip, EditRequest r, ChangeSet out) {
        ToolSettings settings = r.settings;
        int radius = settings.get(RADIUS);
        boolean leveling = settings.tool == Tool.LEVEL;
        int targetY = r.a.getY(), step = 0;
        if (leveling) {
            if (FIXED.equals(settings.get(HEIGHT_SOURCE))) targetY = settings.get(HEIGHT);
        } else step = settings.get(STEP) * (settings.tool == Tool.RAISE ? 1 : -1);
        for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++) {
            if (dx * dx + dz * dz > radius * radius) continue;
            BlockPos center = r.a.add(dx, 0, dz);
            if (clip != null && (center.getX() < clip.min.getX() || center.getX() > clip.max.getX()
                    || center.getZ() < clip.min.getZ() || center.getZ() > clip.max.getZ())) continue;
            ChangeSet.checkLocation(player, center);
            BlockPos top = surface(player.getServerWorld(), center);
            if (top == null) continue;
            IBlockState soil = player.world.getBlockState(top);
            if (!accepts(r, soil)) continue;
            int delta = leveling ? Math.max(-Limits.LEVEL_STEP, Math.min(Limits.LEVEL_STEP, targetY - top.getY())) : step;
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
        if (delta > 0 && !LineMaterial.canPlace(soil, player.world, top)) return;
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
