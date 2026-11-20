package dev.ksu.editor.server;

import dev.ksu.editor.network.EditorReply.Result;
import dev.ksu.editor.structure.*;
import dev.ksu.editor.tool.Box;
import dev.ksu.editor.tool.Limits;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

/** Clipboard and uncommitted preview belong to one authorized server session. */
final class StructureSession {
    StructureData clipboard;
    Draft draft;
    private int sequence;

    static StructureData capture(EntityPlayerMP player, Box box) {
        if (box == null) throw new EditFailure(Result.NO_SELECTION);
        if (box.exceedsVolume(ServerRules.current().get(Limits.VOLUME))) throw new EditFailure(Result.LIMIT);
        int w = box.max.getX() - box.min.getX() + 1;
        int h = box.max.getY() - box.min.getY() + 1;
        int l = box.max.getZ() - box.min.getZ() + 1;
        int volume;
        try { volume = StructureData.volume(w, h, l); }
        catch (IllegalArgumentException e) { throw new EditFailure(Result.LIMIT); }
        char[] blocks = new char[volume];
        WorldServer world = player.getServerWorld();
        int i = 0;
        for (int y = 0; y < h; y++) for (int z = 0; z < l; z++) for (int x = 0; x < w; x++) {
            BlockPos pos = box.min.add(x, y, z);
            ChangeSet.checkLocation(player, pos);
            IBlockState state = world.getBlockState(pos);
            if (state.getBlock().hasTileEntity(state) || world.getTileEntity(pos) != null)
                throw new EditFailure(Result.BLOCK_DATA);
            try { blocks[i++] = StructureData.encode(state); }
            catch (IllegalArgumentException unsupported) { throw new EditFailure(Result.BLOCK_DATA); }
        }
        return new StructureData(w, h, l, blocks);
    }

    void prepare(EntityPlayerMP player, Box selection, StructureAction kind, StructureData imported) {
        StructureData data;
        if (kind.usesSource()) data = capture(player, selection);
        else if (kind == StructureAction.PASTE) {
            if (clipboard == null) throw new EditFailure(Result.NO_CLIP);
            data = clipboard;
        } else if (kind == StructureAction.IMPORT && imported != null) {
            if (ServerRules.current().exceeds(Limits.VOLUME, imported.size())) throw new EditFailure(Result.LIMIT);
            for (int i = 0; i < imported.size(); i++) {
                if (imported.skipped(i)) continue;
                IBlockState state;
                try { state = StructureData.decode(imported.code(i)); }
                catch (RuntimeException invalid) { throw new EditFailure(Result.INVALID); }
                if (state.getBlock().hasTileEntity(state)) throw new EditFailure(Result.BLOCK_DATA);
            }
            data = imported;
        } else throw new EditFailure(Result.INVALID);
        draft = new Draft(++sequence, kind, kind.usesSource() ? selection : null, data);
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

        Draft(int id, StructureAction kind, Box source, StructureData original) {
            this.id = id; this.kind = kind; this.source = source; this.original = original;
        }

        ChangeSet plan(EntityPlayerMP player, BlockPos anchor, StructureData oriented) {
            Map<BlockPos, IBlockState> desired = new LinkedHashMap<>();
            if (source != null) {
                if (!original.sameBlocks(capture(player, source))) throw new EditFailure(Result.CONFLICT);
                for (int i = 0; i < original.size(); i++)
                    desired.put(source.min.add(original.offset(i)), Blocks.AIR.getDefaultState());
            }
            if (kind != StructureAction.DELETE) {
                for (int i = 0; i < oriented.size(); i++) {
                    BlockPos dest = anchor.add(oriented.offset(i));
                    ChangeSet.checkLocation(player, dest);
                    if (oriented.skipped(i)) continue;
                    IBlockState state = StructureData.decode(oriented.code(i));
                    if (state.getBlock().hasTileEntity(state) || state.getBlockHardness(player.world, dest) < 0)
                        throw new EditFailure(Result.PROTECTED);
                    // Destinations win in the overlap. Each world position enters history only once.
                    desired.put(dest, state);
                }
            }
            ChangeSet change = new ChangeSet();
            for (Map.Entry<BlockPos, IBlockState> entry : desired.entrySet())
                change.add(player, null, entry.getKey(), entry.getValue());
            return change;
        }
    }
}
