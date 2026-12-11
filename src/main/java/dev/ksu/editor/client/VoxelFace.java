package dev.ksu.editor.client;

import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;

final class VoxelFace {
    // Minecraft facing order. Vertex bits encode X, Y and Z respectively.
    private static final int[][] QUADS = {
        {0, 1, 5, 4}, {2, 6, 7, 3}, {0, 2, 3, 1}, {4, 5, 7, 6}, {0, 4, 6, 2}, {1, 3, 7, 5}
    };
    static void emit(BufferBuilder buf, BlockPos pos, EnumFacing face, int r, int g, int b, int alpha) {
        for (int corner : QUADS[face.getIndex()])
            buf.pos(pos.getX() + (corner & 1), pos.getY() + ((corner >> 1) & 1),
                    pos.getZ() + ((corner >> 2) & 1)).color(r, g, b, alpha).endVertex();
    }
    private VoxelFace() {}
}
