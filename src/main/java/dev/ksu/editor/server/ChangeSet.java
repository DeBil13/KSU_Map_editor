package dev.ksu.editor.server;

import dev.ksu.editor.EditorLog;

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

/** Each tool visits each destination once. History stores immutable before/after images of directly edited cells. */
final class ChangeSet {
    private final List<Change> changes = new ArrayList<>();

    private BrushWorldChanges brushChanges;
    private final Set<BlockPos> omitted = new HashSet<>();
    private final Map<BlockPos,BlockPos> destinations = new HashMap<>(), sources = new HashMap<>();

    java.util.function.Consumer<BlockPos> onOmitted;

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
        if (onOmitted != null) omitted.forEach(onOmitted);
        omitted.clear();
    }

    static void checkRange(EntityPlayerMP player, BlockPos pos) {
        WorldServer world = player.getServerWorld();
        double reach = ServerRules.reach();
        if (pos.getY() < 0 || pos.getY() >= world.getHeight() || !world.getWorldBorder().contains(pos)
                || (reach > 0 && player.getDistanceSqToCenter(pos) > reach * reach))
            throw new EditFailure(Result.RANGE);
    }

    static void checkLocation(EntityPlayerMP player, BlockPos pos) {
        checkRange(player,pos);
        if (!player.getServerWorld().isBlockLoaded(pos,false)) throw new EditChunks.Missing(pos);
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

    private boolean recorded;
    void apply(EntityPlayerMP player, boolean forward) {
        prune();
        while (!tryApply(player,forward)) prune();
        recorded = true;
    }

    private boolean tryApply(EntityPlayerMP player, boolean forward) {
        WorldServer world = player.getServerWorld();
        List<BlockSnapshot> originals = new ArrayList<>(changes.size());
        for (Change c : changes) {
            checkLocation(player,c.pos);
            ensureMutable(player,c.pos,world.getBlockState(c.pos));
            net.minecraft.tileentity.TileEntity tile = world.getTileEntity(c.pos);
            if (tile != null) BlockSnapshot.checkAccess(player,tile);
            BlockSnapshot desired = forward ? c.after : c.before;
            if (!ServerRules.current().blocks.editable(desired.state)) throw new EditFailure(Result.MATERIAL);
            try {
                originals.add(recorded ? BlockSnapshot.capture(world,c.pos) : c.before);
                desired.validate(player,c.pos);
            } catch (EditFailure failure) {
                if (recorded || failure.reason != Result.BLOCK_DATA) throw failure;
                omit(c.pos);
            }
        }
        if (!omitted.isEmpty()) return false;

        if (brushChanges != null) brushChanges.check(player,forward);
        Change current = null;
        boolean writing = false;
        try {
            BlockRestore batch = new BlockRestore(player);
            for (Change c : changes) {
                current = c;
                writing = true;
                BlockSnapshot desired = forward ? c.after : c.before;
                batch.state(c.pos,desired);
            }
            current = null;
            batch.finish();
            List<BlockSnapshot> settled = null;
            if (!recorded) {
                settled = new ArrayList<>(changes.size());
                for (Change c : changes) {
                    current = c;
                    settled.add(BlockSnapshot.capture(world,c.pos));
                }
            }
            current = null;
            if (brushChanges != null) brushChanges.apply(player,forward);
            if (settled != null) {
                for (int i=0; i<changes.size(); i++) changes.get(i).after = settled.get(i);
                changes.removeIf(c -> c.before.same(c.after));
            }
            return true;
        } catch (RuntimeException failure) {
            if (writing) {
                EditorLog.critical("history","Rolling back a failed world edit at "+(current == null ? "finalization" : current.pos),failure);
                BlockRestore rollback = new BlockRestore(player);
                for (int i=0; i<changes.size(); i++) rollback.state(changes.get(i).pos,originals.get(i));
                rollback.finish();
            }
            if (!recorded && current != null && (!(failure instanceof EditFailure) || ((EditFailure)failure).reason == Result.BLOCK_DATA)) {
                omit(current.pos);
                return false;
            }
            if (failure instanceof EditFailure) throw failure;
            throw new EditFailure(Result.BLOCK_DATA);
        }
    }

    private static final class Change {
        final BlockPos pos;
        final BlockSnapshot before;
        BlockSnapshot after;
        Change(BlockPos pos, BlockSnapshot before, BlockSnapshot after) {
            this.pos = pos;
            this.before = before;
            this.after = after;
        }
    }
}
