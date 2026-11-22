package dev.ksu.editor.tool;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.block.properties.PropertyBool;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.junit.Test;
import static org.junit.Assert.*;

public class LineMaterialTest {
    @Test public void unavailableVariantAtProbePositionDoesNotBreakMaterialSelection() {
        Bootstrap.register();
        Block variant = new Block(Material.ROCK) {
            @Override public float getBlockHardness(IBlockState state, World world, BlockPos pos) {
                return Blocks.AIR.getDefaultState().getValue(PropertyBool.create("variant")) ? 1 : 2;
            }
        };
        assertFalse(LineMaterial.canPlace(variant.getDefaultState(), null, BlockPos.ORIGIN));
        assertTrue(LineMaterial.canPlace(Blocks.STONE.getDefaultState(), null, BlockPos.ORIGIN));
        assertFalse(LineMaterial.canPlace(Blocks.BEDROCK.getDefaultState(), null, BlockPos.ORIGIN));
    }
}
