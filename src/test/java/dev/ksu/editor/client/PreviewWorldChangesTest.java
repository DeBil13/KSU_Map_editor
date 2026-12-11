package dev.ksu.editor.client;

import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.util.math.BlockPos;
import org.junit.BeforeClass;
import org.junit.Test;
import static org.junit.Assert.*;

public class PreviewWorldChangesTest {
    @BeforeClass public static void register() { Bootstrap.register(); }

    @Test public void lightingAndRedrawsAfterAnEditDoNotKeepRestartingThePlan() {
        PreviewWorldChanges changes = new PreviewWorldChanges();
        BlockPos p = new BlockPos(8,64,8);
        changes.reset(p);
        changes.notifyBlockUpdate(null,p,Blocks.AIR.getDefaultState(),Blocks.STONE.getDefaultState(),3);
        assertTrue(changes.dirty);
        changes.reset(p);
        for (int i=0;i<100;i++) {
            changes.notifyLightSet(p);
            changes.markBlockRangeForRenderUpdate(7,63,7,9,65,9);
            changes.notifyBlockUpdate(null,p,Blocks.STONE.getDefaultState(),Blocks.STONE.getDefaultState(),2);
        }
        assertFalse(changes.dirty);
        changes.notifyBlockUpdate(null,p.up(2),Blocks.STONE.getDefaultState(),Blocks.AIR.getDefaultState(),3);
        assertFalse(changes.dirty);
        changes.include(p.east(8));
        changes.notifyBlockUpdate(null,p.east(9),Blocks.STONE.getDefaultState(),Blocks.AIR.getDefaultState(),3);
        assertTrue(changes.dirty);
    }

    @Test public void wholeChunkPacketsStillInvalidateIntersectingPlans() {
        PreviewWorldChanges changes = new PreviewWorldChanges();
        changes.reset(new BlockPos(-4,50,4));
        changes.markBlockRangeForRenderUpdate(0,0,0,15,256,15);
        assertFalse(changes.dirty);
        changes.markBlockRangeForRenderUpdate(-16,0,0,-1,256,15);
        assertTrue(changes.dirty);
    }
}
