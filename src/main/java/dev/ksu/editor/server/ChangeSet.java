package dev.ksu.editor.server;

import dev.ksu.editor.network.EditorReply.Result;
import dev.ksu.editor.tool.Box;
import dev.ksu.editor.tool.Limits;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashMap;
import java.util.HashSet;
import java.util.ArrayDeque;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

/** Each tool visits each destination once. Saved states support conflict-aware undo and redo. */
final class ChangeSet {
    private final List<Change> changes = new ArrayList<>();

    private BrushWorldChanges brushChanges;
    private final Set<BlockPos> omitted = new HashSet<>();
    private final Map<BlockPos,BlockPos> destinations = new HashMap<>(), sources = new HashMap<>();

    void omit(BlockPos pos) { omitted.add(pos); }

    void link(BlockPos from, BlockPos to) {
        if (from.equals(to)) return;
        destinations.put(from,to);
        sources.put(to,from);
    }

    // Moving through an overlapping selection links all cells in the same chain.
    private void prune() {
        if (omitted.isEmpty()) return;
        ArrayDeque<BlockPos> queue = new ArrayDeque<>(omitted);
        while (!queue.isEmpty()) {
            BlockPos p = queue.removeFirst();
            BlockPos a = sources.get(p), b = destinations.get(p);
            if (a != null && omitted.add(a)) queue.addLast(a);
            if (b != null && omitted.add(b)) queue.addLast(b);
        }
        changes.removeIf(c -> omitted.contains(c.pos));
        omitted.clear();
    }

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
        if (player.world.getBlockState(pos) == after) return;
        record(player, pos, new BlockSnapshot(after, null));
    }

    void put(EntityPlayerMP player, BlockPos pos, BlockSnapshot desired) {
        checkLocation(player, pos);
        record(player, pos, desired);
    }

    private void record(EntityPlayerMP player, BlockPos pos, BlockSnapshot desired) {
        WorldServer world = player.getServerWorld();
        net.minecraft.tileentity.TileEntity tile = world.getTileEntity(pos);
        if (tile != null) BlockSnapshot.checkAccess(player,tile);
        BlockSnapshot before;
        try {
            before = BlockSnapshot.capture(world,pos);
            if (before.same(desired)) return;
            before.validate(player,pos);
            desired.validate(player,pos);
        } catch (EditFailure failure) {
            if (failure.reason != Result.BLOCK_DATA) throw failure;
            omit(pos);
            return;
        }
        if (!ServerRules.current().blocks.editable(desired.state)) throw new EditFailure(Result.MATERIAL);
        ensureMutable(player, pos, before.state);
        if (ServerRules.current().exceeds(Limits.BLOCKS, (long) changes.size() + 1)) throw new EditFailure(Result.LIMIT);
        changes.add(new Change(pos, before, desired));
    }

    private static void ensureMutable(EntityPlayerMP player, BlockPos pos, IBlockState state) {
        WorldServer world = player.getServerWorld();
        if (!world.isBlockModifiable(player, pos) || !ServerRules.current().blocks.editable(state))
            throw new EditFailure(Result.PROTECTED);
    }

    void include(BrushWorldChanges extra) {
        brushChanges = extra;
        if (ServerRules.current().exceeds(Limits.BLOCKS,(long)changes.size()+extra.size())) throw new EditFailure(Result.LIMIT);
    }

    int size() { return changes.size() + (brushChanges == null ? 0 : brushChanges.size()); }

    void apply(EntityPlayerMP player, boolean forward) {
        prune();
        while (!tryApply(player, forward)) prune();
    }

    private boolean tryApply(EntityPlayerMP player, boolean forward) {
        WorldServer world = player.getServerWorld();
        // Validate the entire stroke before touching the first block.
        for (Change c : changes) {
            checkLocation(player, c.pos);
            BlockSnapshot expected = forward ? c.before : c.after;
            BlockSnapshot desired = forward ? c.after : c.before;
            try {
                if (!expected.same(BlockSnapshot.capture(world,c.pos))) throw new EditFailure(Result.CONFLICT,c.pos);
                desired.validate(player,c.pos);
            } catch (EditFailure failure) {
                if (failure.reason != Result.BLOCK_DATA) throw failure;
                omit(c.pos);
                continue;
            }
            ensureMutable(player, c.pos, expected.state);
            net.minecraft.tileentity.TileEntity current = world.getTileEntity(c.pos);
            if (current != null) BlockSnapshot.checkAccess(player, current);
            if (!ServerRules.current().blocks.editable(desired.state)) throw new EditFailure(Result.MATERIAL);
        }

        prune();
        int applied = 0;
        Change currentChange = null;
        try {
            for (Change c : changes) {
                currentChange = c;
                // Work runs on the server thread. Earlier writes can update neighboring cells
                // (e.g. removing a log marks leaves for decay) after the batch preflight.
                ensureMutable(player,c.pos,world.getBlockState(c.pos));
                net.minecraft.tileentity.TileEntity tile = world.getTileEntity(c.pos);
                if (tile != null) BlockSnapshot.checkAccess(player,tile);
                applied++;
                (forward ? c.after : c.before).write(player, c.pos);
            }
            // Undo must compare against the state after all neighboring blocks finished updating.
            List<BlockSnapshot> settled = new ArrayList<>(changes.size());
            for (Change c : changes) {
                currentChange = c;
                settled.add(BlockSnapshot.capture(world,c.pos));
            }
            currentChange = null;
            if (brushChanges != null) brushChanges.apply(player,forward);
            for (int i=0; i<changes.size(); i++) {
                if (forward) changes.get(i).after = settled.get(i);
                else changes.get(i).before = settled.get(i);
            }
            return true;
        } catch (RuntimeException failure) {
            boolean restored = true;
            for (int i = applied - 1; i >= 0; i--) {
                Change c = changes.get(i);
                try { (forward ? c.before : c.after).write(player,c.pos); }
                catch (RuntimeException restoreFailure) {
                    restored = false;
                    org.apache.logging.log4j.LogManager.getLogger("ksueditor").error("Failed to restore block at {}",c.pos,restoreFailure);
                }
            }
            // A callback may also have touched a planned cell that we had not reached yet.
            for (int i=applied; applied > 0 && i<changes.size(); i++) {
                Change c = changes.get(i);
                BlockSnapshot original = forward ? c.before : c.after;
                try {
                    if (!original.same(BlockSnapshot.capture(world,c.pos))) original.write(player,c.pos);
                } catch (RuntimeException restoreFailure) {
                    restored = false;
                    org.apache.logging.log4j.LogManager.getLogger("ksueditor").error("Failed to restore neighbor at {}",c.pos,restoreFailure);
                }
            }
            if (!restored) throw new EditFailure(Result.BLOCK_DATA);
            if (currentChange != null && (!(failure instanceof EditFailure) || ((EditFailure)failure).reason == Result.BLOCK_DATA)) {
                omit(currentChange.pos);
                return false;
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
