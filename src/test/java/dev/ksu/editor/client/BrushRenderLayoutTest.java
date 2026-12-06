package dev.ksu.editor.client;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.math.BlockPos;
import org.junit.BeforeClass;
import org.junit.Test;
import static org.junit.Assert.*;

public class BrushRenderLayoutTest {
    @BeforeClass public static void setup() { Bootstrap.register(); }

    @Test(timeout=10000) public void parallelPartsKeepTheShellAndExposeFacesNextToRemovedBlocks() throws Exception {
        Map<BlockPos,IBlockState> cells = new HashMap<>();
        for (BlockPos pos : BlockPos.getAllInBox(BlockPos.ORIGIN,new BlockPos(9,9,9)))
            cells.put(pos,Blocks.STONE.getDefaultState());
        BlockPos hole = new BlockPos(5,5,5);
        cells.put(hole,Blocks.AIR.getDefaultState());
        BrushRenderLayout layout = new BrushRenderLayout(cells);
        cells.clear(); // Workers own their snapshot.
        try {
            List<BrushRenderLayout.Part> parts;
            while ((parts = layout.completed()) == null) Thread.sleep(1);
            Set<BlockPos> shell = new HashSet<>();
            Map<BlockPos,Integer> removed = new HashMap<>();
            for (BrushRenderLayout.Part part : parts) {
                for (BlockPos pos : part.layers.get(BlockRenderLayer.SOLID.ordinal())) assertTrue(shell.add(pos));
                removed.putAll(part.coloredFaces);
            }
            assertEquals(1000-512+6,shell.size());
            assertTrue(shell.contains(hole.east()));
            assertFalse(shell.contains(hole));
            assertEquals(Integer.valueOf(63),removed.get(hole));
        } finally { layout.cancel(); }
    }
}
