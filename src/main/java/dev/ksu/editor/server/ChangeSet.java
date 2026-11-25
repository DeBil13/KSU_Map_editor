package dev.ksu.editor.server;

import dev.ksu.editor.network.EditorReply.Result;
import dev.ksu.editor.tool.Box;
import dev.ksu.editor.tool.Limits;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

/** Each tool visits each destination once. Saved states support conflict-aware undo and redo. */
final class ChangeSet {
    private final List<Change> changes = new ArrayList<>();


    static void checkLocation(EntityPlayerMP player, BlockPos pos) {
        WorldServer world = player.getServerWorld();
        double reach = ServerRules.reach();
        if (pos.getY() < 0 || pos.getY() >= world.getHeight() || !world.getWorldBorder().contains(pos)
                || (reach > 0 && player.getDistanceSqToCenter(pos) > reach * reach))
            throw new EditFailure(Result.RANGE);
        if (!world.isBlockLoaded(pos, false)) throw new EditFailure(Result.UNLOADED);
    }

    void add(EntityPlayerMP player, Box clip, BlockPos pos, IBlockState after) {
        if (clip != null && !clip.contains(pos)) return;
        checkLocation(player, pos);
        WorldServer world = player.getServerWorld();
        IBlockState before = world.getBlockState(pos);
        if (before == after) return;
        if (!ServerRules.current().blocks.editable(after)) throw new EditFailure(Result.MATERIAL);
        ensureMutable(player, pos, before);
        if (ServerRules.current().exceeds(Limits.BLOCKS, (long) changes.size() + 1)) throw new EditFailure(Result.LIMIT);
        changes.add(new Change(pos, before, after));
    }

    private static void ensureMutable(EntityPlayerMP player, BlockPos pos, IBlockState state) {
        WorldServer world = player.getServerWorld();
        if (!world.isBlockModifiable(player, pos) || !ServerRules.current().blocks.editable(state)
                || state.getBlock().hasTileEntity(state) || world.getTileEntity(pos) != null)
            throw new EditFailure(Result.PROTECTED);
    }

    int size() { return changes.size(); }

    void apply(EntityPlayerMP player, boolean forward) {
        WorldServer world = player.getServerWorld();
        // Validate the entire stroke before touching the first block.
        for (Change c : changes) {
            checkLocation(player, c.pos);
            IBlockState expected = forward ? c.before : c.after;
            if (world.getBlockState(c.pos) != expected) throw new EditFailure(Result.CONFLICT);
            ensureMutable(player, c.pos, expected);
        }

        int applied = 0;
        try {
            for (Change c : changes) {
                if (world.getBlockState(c.pos) != (forward ? c.before : c.after)
                        || !world.setBlockState(c.pos, forward ? c.after : c.before, 2))
                    throw new EditFailure(Result.CONFLICT);
                applied++;
            }
        } catch (RuntimeException failure) {
            for (int i = applied - 1; i >= 0; i--) {
                Change c = changes.get(i);
                world.setBlockState(c.pos, forward ? c.before : c.after, 2);
            }
            throw failure;
        }
    }

    private static final class Change {
        final BlockPos pos;
        final IBlockState before, after;
        Change(BlockPos pos, IBlockState before, IBlockState after) {
            this.pos = pos;
            this.before = before;
            this.after = after;
        }
    }
}
