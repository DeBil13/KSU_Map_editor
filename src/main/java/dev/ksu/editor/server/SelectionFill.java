package dev.ksu.editor.server;

import dev.ksu.editor.network.EditRequest;
import dev.ksu.editor.network.EditorReply.Result;
import dev.ksu.editor.structure.StructureData;
import dev.ksu.editor.tool.Box;
import dev.ksu.editor.tool.Limits;
import dev.ksu.editor.tool.brush.BrushAssets;
import dev.ksu.editor.tool.brush.BrushNoise;
import java.util.Collections;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.math.BlockPos;

final class SelectionFill {
    static ChangeSet plan(EntityPlayerMP player, Box box, EditRequest r) {
        if (box == null) throw new EditFailure(Result.NO_SELECTION);
        Limits limits = ServerRules.current();
        if (box.exceedsVolume(limits.get(Limits.VOLUME))) throw new EditFailure(Result.LIMIT);
        IBlockState material = StructureData.material(r.material);
        boolean palette = r.material == -1;
        if (palette && r.palette.isEmpty()) throw new EditFailure(Result.MATERIAL);
        if (!palette && (!r.palette.isEmpty() || material == null || r.material != 0 && !limits.blocks.material(material)))
            throw new EditFailure(Result.MATERIAL);
        // Replace the region as a batch, without invoking breakBlock on outgoing blocks.
        ChangeSet changes = new ChangeSet(true);
        BrushAssets assets = new BrushAssets(r.palette,Collections.emptyList());
        long seed = player.getServerWorld().rand.nextLong();
        Runtime vm = Runtime.getRuntime();
        long affordable = Math.max(1,(vm.maxMemory()-vm.totalMemory()+vm.freeMemory())/1536);
        if (box.exceedsVolume(affordable)) throw new EditFailure(Result.MEMORY);
        box.volume.columns(null,(x,z,bottom,top) -> {
            for (long y=bottom; y<=top; y++) {
                BlockPos pos = new BlockPos(x,(int)y,z);
                ChangeSet.checkLocation(player,pos);
                IBlockState before = player.world.getBlockState(pos);
                if (!r.mask.accepts(before,r.maskBlocks) || r.material!=0 && r.fillOnly && !player.world.isAirBlock(pos)) continue;
                IBlockState next = palette ? assets.paint(null,BrushNoise.unit(seed,pos.toLong(),2)) : material;
                if (next != null) changes.add(player,null,pos,next);
            }
        });
        return changes;
    }
    private SelectionFill() {}
}
