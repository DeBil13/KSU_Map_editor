package dev.ksu.editor.tool;

import net.minecraft.block.BlockFalling;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

public final class LineMaterial {
    public static boolean canPlace(IBlockState state, World world, BlockPos pos) {
        return state != null && state.isFullCube() && state.getMaterial().isSolid()
                && !state.getBlock().hasTileEntity(state) && !(state.getBlock() instanceof BlockFalling)
                && hasUsableHardness(state, world, pos);
    }

    public static boolean hasUsableHardness(IBlockState state, World world, BlockPos pos) {
        try {
            return state.getBlockHardness(world, pos) >= 0;
        } catch (IllegalArgumentException incompatibleState) {
            // Some mod blocks read variant properties from the block currently at pos.
            return false;
        }
    }

    private LineMaterial() {}
}
