package dev.ksu.editor.tool;

import net.minecraft.block.BlockFalling;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

public final class LineMaterial {
    public static boolean canPlace(IBlockState state, World world, BlockPos pos) {
        return state != null && state.isFullCube() && state.getMaterial().isSolid()
                && !state.getBlock().hasTileEntity(state) && !(state.getBlock() instanceof BlockFalling)
                && state.getBlockHardness(world, pos) >= 0;
    }

    private LineMaterial() {}
}
