package dev.ksu.editor.server;

import dev.ksu.editor.structure.*;
import dev.ksu.editor.tool.Box;
import java.util.BitSet;
import java.util.Collections;
import net.minecraft.util.math.BlockPos;
import net.minecraft.nbt.NBTTagCompound;
import org.junit.Test;
import static org.junit.Assert.*;

public class StructureConfirmationTest {
    @Test public void keepsLiveTileDataAndExcludesChangedVariantsAndOriginalHoles() {
        BitSet holes = new BitSet();
        holes.set(2);
        NBTTagCompound old = new NBTTagCompound();
        old.setString("id","test:container");
        old.setInteger("timer",1);
        StructureData before = new StructureData(3,1,1,new int[]{32,16,0},holes,Collections.singletonMap(0,old));
        NBTTagCompound now = old.copy();
        now.setInteger("timer",7);
        StructureData live = new StructureData(3,1,1,new int[]{32,17,16},new BitSet(),Collections.singletonMap(0,now));
        Box region = new Box(BlockPos.ORIGIN,BlockPos.ORIGIN.east(2));
        StructureSession.Draft draft = new StructureSession.Draft(1,StructureAction.CUT,region,before,region);
        BitSet excluded = new BitSet();
        StructureData result = draft.reconcile(live,excluded);
        assertEquals(7,result.tile(0).getInteger("timer"));
        assertFalse(result.skipped(0));
        assertTrue(result.skipped(1));
        assertTrue(result.skipped(2));
        assertEquals(1,before.tile(0).getInteger("timer"));
    }
}
