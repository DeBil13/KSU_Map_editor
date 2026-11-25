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
        add(player, clip, pos, after, null);
    }

    void add(EntityPlayerMP player, Box clip, BlockPos pos, IBlockState after, net.minecraft.nbt.NBTTagCompound tile) {
        if (clip != null && !clip.contains(pos)) return;
        checkLocation(player, pos);
        WorldServer world = player.getServerWorld();
        BlockSnapshot before = BlockSnapshot.capture(world, pos);
        BlockSnapshot desired = new BlockSnapshot(after, tile);
        if (before.same(desired) || before.state == after && tile == null) return;
        if (!ServerRules.current().blocks.editable(after)) throw new EditFailure(Result.MATERIAL);
        ensureMutable(player, pos, before.state);
        before.validate(player, pos);
        desired.validate(player, pos);
        if (ServerRules.current().exceeds(Limits.BLOCKS, (long) changes.size() + 1)) throw new EditFailure(Result.LIMIT);
        changes.add(new Change(pos, before, desired));
    }

    private static void ensureMutable(EntityPlayerMP player, BlockPos pos, IBlockState state) {
        WorldServer world = player.getServerWorld();
        if (!world.isBlockModifiable(player, pos) || !ServerRules.current().blocks.editable(state))
            throw new EditFailure(Result.PROTECTED);
    }

    int size() { return changes.size(); }

    void apply(EntityPlayerMP player, boolean forward) {
        WorldServer world = player.getServerWorld();
        // Validate the entire stroke before touching the first block.
        for (Change c : changes) {
            checkLocation(player, c.pos);
            BlockSnapshot expected = forward ? c.before : c.after;
            BlockSnapshot desired = forward ? c.after : c.before;
            if (!expected.same(BlockSnapshot.capture(world, c.pos))) throw new EditFailure(Result.CONFLICT);
            ensureMutable(player, c.pos, expected.state);
            if (!ServerRules.current().blocks.editable(desired.state)) throw new EditFailure(Result.MATERIAL);
        }

        int applied = 0;
        try {
            for (Change c : changes) {
                if (!(forward ? c.before : c.after).same(BlockSnapshot.capture(world, c.pos)))
                    throw new EditFailure(Result.CONFLICT);
                applied++;
                (forward ? c.after : c.before).write(player, c.pos);
                // Include default tile data and normalization performed by the block itself.
                if (forward) c.after = BlockSnapshot.capture(world, c.pos);
                else c.before = BlockSnapshot.capture(world, c.pos);
            }
        } catch (RuntimeException failure) {
            for (int i = applied - 1; i >= 0; i--) {
                Change c = changes.get(i);
                (forward ? c.before : c.after).write(player, c.pos);
            }
            if (failure instanceof EditFailure) throw failure;
            throw new EditFailure(Result.BLOCK_DATA);
        }
    }

    private static final class Change {
        final BlockPos pos;
        BlockSnapshot before, after;
        Change(BlockPos pos, BlockSnapshot before, BlockSnapshot after) {
            this.pos = pos;
            this.before = before;
            this.after = after;
        }
    }
}
