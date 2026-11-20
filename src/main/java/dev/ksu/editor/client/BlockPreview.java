package dev.ksu.editor.client;

import dev.ksu.editor.tool.Mask;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.*;
import net.minecraft.world.World;
import org.lwjgl.opengl.GL11;

/** Cached exposed faces for any tool that previews a single material in world cells. */
final class BlockPreview {
    static long budget() {
        Minecraft mc = Minecraft.getMinecraft();
        return Math.max(1L, (long) mc.displayWidth * mc.displayHeight / 16);
    }

    static final class Full extends RuntimeException {
        Full() { super(null, null, false, false); }
    }

    private BlockPos meshOrigin;
    private Set<BlockPos> cached;
    private Mask mask;
    private Block sample;
    private IBlockState material;
    private long maskTick;
    private BufferBuilder.State mesh;

    void clear() { cached = null; mesh = null; }

    void draw(Set<BlockPos> cells, IBlockState fill, Mask filter, Block maskBlock, BlockPos anchor, Vec3d camera) {
        if (cells.isEmpty()) { clear(); return; }
        GlStateManager.pushMatrix();
        GlStateManager.translate(anchor.getX() - camera.x, anchor.getY() - camera.y, anchor.getZ() - camera.z);
        World world = Minecraft.getMinecraft().world;
        long interval = world.getTotalWorldTime() / 5;
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        GlStateManager.enablePolygonOffset();
        GlStateManager.doPolygonOffset(-1, -2);
        buf.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        if (cached == cells && anchor.equals(meshOrigin) && mask == filter && sample == maskBlock && material == fill
                && (mask == Mask.OFF || interval == maskTick)) buf.setVertexState(mesh);
        else {
            cached = cells;
            meshOrigin = anchor;
            mask = filter;
            sample = maskBlock;
            material = fill;
            maskTick = interval;
            Set<BlockPos> visible = cached;
            if (mask != Mask.OFF) {
                visible = new HashSet<>();
                int id = Block.getIdFromBlock(sample);
                for (BlockPos p : cached)
                    if (mask.accepts(Block.getIdFromBlock(world.getBlockState(p).getBlock()), id)) visible.add(p);
            }
            int color = material.getMapColor(world, anchor).colorValue;
            for (BlockPos p : visible) {
                BlockPos local = p.subtract(anchor);
                for (EnumFacing face : EnumFacing.VALUES) {
                    if (visible.contains(p.offset(face))) continue;
                    double shade = face == EnumFacing.UP ? 1 : face.getAxis() == EnumFacing.Axis.X ? .75 : .85;
                    VoxelFace.emit(buf, local, face, (int) ((65 + (color >> 16 & 255) * .52) * shade),
                            (int) ((130 + (color >> 8 & 255) * .48) * shade),
                            (int) ((140 + (color & 255) * .44) * shade), 115);
                }
            }
            mesh = buf.getVertexState();
        }
        tess.draw();
        GlStateManager.disablePolygonOffset();
        GlStateManager.doPolygonOffset(0, 0);
        GlStateManager.popMatrix();
    }
}
