package dev.ksu.editor.server;

import java.util.BitSet;
import dev.ksu.editor.network.EditorReply.Result;
import dev.ksu.editor.structure.*;
import dev.ksu.editor.tool.Box;
import dev.ksu.editor.tool.Limits;

import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

/** Clipboard and uncommitted preview belong to one authorized server session. */
final class StructureSession {
    StructureData clipboard;
    Box clipboardRegion;
    Draft draft;
    private int sequence;

    static StructureData capture(EntityPlayerMP player, Box box) {
        return capture(player,box,null);
    }

    private static StructureData capture(EntityPlayerMP player, Box box, StructureData expected) {
        if (box == null) throw new EditFailure(Result.NO_SELECTION);
        if (box.exceedsVolume(ServerRules.current().get(Limits.VOLUME))) throw new EditFailure(Result.LIMIT);
        int w = box.max.getX() - box.min.getX() + 1;
        int h = box.max.getY() - box.min.getY() + 1;
        int l = box.max.getZ() - box.min.getZ() + 1;
        int volume;
        try { volume = StructureData.volume(w, h, l); }
        catch (IllegalArgumentException e) { throw new EditFailure(Result.LIMIT); }
        Map<Integer, NBTTagCompound> tiles = new java.util.HashMap<>();
        BitSet skipped = new BitSet();
        int[] blocks = new int[volume];
        WorldServer world = player.getServerWorld();
        for (int y = 0; y < h; y++) for (int z = 0; z < l; z++) for (int x = 0; x < w; x++) {
            BlockPos pos = box.min.add(x, y, z);
            int i = (y * l + z) * w + x;
            if (!box.contains(pos) || expected != null && expected.skipped(i)) {
                skipped.set(i);
                continue;
            }
            ChangeSet.checkLocation(player, pos);
            IBlockState state = world.getBlockState(pos);
            if (expected != null) {
                try {
                    if (StructureData.encode(state) != expected.code(i)) { skipped.set(i); continue; }
                } catch (RuntimeException unreadable) { skipped.set(i); continue; }
            }
            if (!ServerRules.current().blocks.editable(state)) throw new EditFailure(Result.MATERIAL);
            net.minecraft.tileentity.TileEntity tile = world.getTileEntity(pos);
            if (tile != null) BlockSnapshot.checkAccess(player,tile);
            try {
                BlockSnapshot snapshot = BlockSnapshot.capture(world,pos);
                snapshot.validate(player,pos);
                int code = StructureData.encode(state);
                StructureData.decode(code);
                blocks[i] = code;
                if (snapshot.tag != null) tiles.put(i,snapshot.tag);
            } catch (EditFailure failure) {
                if (failure.reason != Result.BLOCK_DATA) throw failure;
                skipped.set(i);
            } catch (RuntimeException unsupportedState) { skipped.set(i); }
        }
        return new StructureData(w, h, l, blocks, skipped, tiles);
    }

    void prepare(EntityPlayerMP player, Box selection, StructureAction kind, StructureData imported) {
        StructureData data;
        if (kind.usesSource()) data = capture(player, selection);
        else if (kind == StructureAction.PASTE) {
            if (clipboard == null) throw new EditFailure(Result.NO_CLIP);
            data = clipboard;
        } else if (kind == StructureAction.IMPORT && imported != null) {
            if (ServerRules.current().exceeds(Limits.VOLUME, imported.size())) throw new EditFailure(Result.LIMIT);
            BitSet invalidTiles = new BitSet();
            for (int i = 0; i < imported.size(); i++) {
                if (imported.skipped(i)) continue;
                IBlockState state;
                try { state = StructureData.decode(imported.code(i)); }
                catch (RuntimeException invalid) { throw new EditFailure(Result.INVALID); }
                if (!ServerRules.current().blocks.editable(state)) throw new EditFailure(Result.MATERIAL);
                try { new BlockSnapshot(state, imported.tile(i)).validate(player, player.getPosition()); }
                catch (EditFailure failure) {
                    if (failure.reason != Result.BLOCK_DATA) throw failure;
                    invalidTiles.set(i);
                }
            }
            data = imported.without(invalidTiles);
        } else throw new EditFailure(Result.INVALID);
        draft = new Draft(++sequence, kind, kind.usesSource() ? selection : null, data,
                kind == StructureAction.PASTE ? clipboardRegion : kind.usesSource() ? selection : null);
    }

    Draft require(int id) {
        if (draft == null || draft.id != id) throw new EditFailure(Result.STALE);
        return draft;
    }

    static final class Draft {
        final int id;
        final StructureAction kind;
        final Box source;
        final StructureData original;
        final Box region;

        Draft(int id, StructureAction kind, Box source, StructureData original, Box region) {
            this.region = region;
            this.id = id; this.kind = kind; this.source = source; this.original = original;
        }

        Box bounds(StructureData data, BlockPos pos, Orientation orientation) {
            Box bounds = data.bounds(pos);
            return region == null ? bounds : new Box(bounds.min, bounds.max, region.volume.shape,
                    orientation.mappedAxis(region.volume.axis));
        }

        StructureData current(EntityPlayerMP player, BitSet omitted) {
            if (source == null) return original;
            return reconcile(capture(player,source,original),omitted);
        }

        StructureData reconcile(StructureData live, BitSet omitted) {
            for (int i=0; i<original.size(); i++) {
                if (original.skipped(i) || live.skipped(i) || original.code(i)!=live.code(i)) omitted.set(i);
            }
            return live.without(omitted);
        }

        ChangeSet plan(EntityPlayerMP player, BlockPos anchor, StructureData current, StructureData oriented,
                       Orientation orientation, boolean fillOnly, boolean includeAir, BitSet omitted) {
            // Replace the region as a batch, without invoking breakBlock on outgoing blocks.
            ChangeSet change = new ChangeSet(kind == StructureAction.DELETE);
            Map<BlockPos, BlockSnapshot> desired = new LinkedHashMap<>();
            if (source != null) {
                change.onOmitted = pos -> {
                    if (source.contains(pos)) {
                        BlockPos local = pos.subtract(source.min);
                        omitted.set(original.index(local.getX(),local.getY(),local.getZ()));
                    }
                };
                for (int i = 0; i < original.size(); i++) {
                    BlockPos offset = original.offset(i);
                    BlockPos from = source.min.add(offset);
                    if (original.skipped(i)) {
                        if (source.contains(from)) change.omit(from);
                        continue;
                    }
                    if (kind != StructureAction.DELETE) {
                        BlockPos local = orientation.offset(offset,original.width,original.height,original.length);
                        change.link(from,anchor.add(local));
                        if (oriented.skipped(oriented.index(local.getX(),local.getY(),local.getZ()))) {
                            change.omit(from);
                            continue;
                        }
                    }
                    if (current.skipped(i)) { change.omit(from); continue; }
                    if (fillOnly && kind != StructureAction.DELETE) {
                        BlockPos dest = anchor.add(orientation.offset(offset, original.width, original.height, original.length));
                        ChangeSet.checkLocation(player, dest);
                        if (!player.world.isAirBlock(dest)) { change.omit(from); continue; }
                    }
                    desired.put(source.min.add(offset), new BlockSnapshot(Blocks.AIR.getDefaultState(), null));
                }
            }
            if (kind != StructureAction.DELETE) {
                for (int i = 0; i < oriented.size(); i++) {
                    BlockPos dest = anchor.add(oriented.offset(i));
                    if (oriented.skipped(i) || source == null && !includeAir && oriented.code(i) == 0) continue;
                    ChangeSet.checkLocation(player, dest);
                    if (fillOnly && !player.world.isAirBlock(dest)) continue;
                    IBlockState state = StructureData.decode(oriented.code(i));
                    if (!ServerRules.current().blocks.editable(state))
                        throw new EditFailure(Result.PROTECTED);
                    // Destinations win in the overlap. Each world position enters history only once.
                    desired.put(dest, new BlockSnapshot(state, oriented.tile(i)));
                }
            }
            for (Map.Entry<BlockPos, BlockSnapshot> entry : desired.entrySet())
                change.put(player, entry.getKey(), entry.getValue());
            return change;
        }
    }
}
