package dev.ksu.editor.client;

import dev.ksu.editor.tool.BezierPath;
import dev.ksu.editor.tool.BezierPath.Knot;
import dev.ksu.editor.tool.Mask;
import dev.ksu.editor.tool.PenStroke;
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

final class PenOverlay {
    private Set<BlockPos> cached;
    private Mask mask;
    private Block sample;
    private IBlockState material;
    private long maskTick;
    private BufferBuilder.State mesh;

    void clear() { cached = null; mesh = null; }

    void draw(EditorModel m, Vec3d cameraOrigin, float scale, PenAxes axes, PenAxes.Axis active) {
        PenDraft draft = m.pen;
        if (draft.knots.isEmpty()) { clear(); return; }
        BlockPos anchor = new BlockPos(draft.knots.get(0).point);
        GlStateManager.pushMatrix();
        GlStateManager.translate(anchor.getX() - cameraOrigin.x, anchor.getY() - cameraOrigin.y, anchor.getZ() - cameraOrigin.z);
        if (!m.stroke.blocks.isEmpty()) drawBlocks(m, anchor);
        else clear();

        GlStateManager.disableDepth();
        BufferBuilder buf = Tessellator.getInstance().getBuffer();
        Vec3d origin = new Vec3d(anchor);
        buf.begin(GL11.GL_LINE_STRIP, DefaultVertexFormats.POSITION_COLOR);
        int pathColor = m.stroke.error == null ? 0x52e5ec : 0xff6058;
        for (Vec3d point : m.stroke.line) vertex(buf, point, origin, pathColor);
        Tessellator.getInstance().draw();

        axes.draw(origin, PenStroke.snapStep(m.settings()), active);
        GL11.glPointSize(4 * scale);
        buf.begin(GL11.GL_POINTS, DefaultVertexFormats.POSITION_COLOR);
        for (Knot knot : draft.knots) vertex(buf, knot.point, origin, 0xe9ffff);
        Tessellator.getInstance().draw();
        if (draft.selected >= 0) {
            Vec3d p = draft.knots.get(draft.selected).point;
            Vec3d in = BezierPath.handle(draft.knots, draft.closed, draft.selected, false);
            Vec3d out = BezierPath.handle(draft.knots, draft.closed, draft.selected, true);
            buf.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
            vertex(buf, in, origin, 0xffab65); vertex(buf, p, origin, 0xffab65);
            vertex(buf, p, origin, 0xa9ea82); vertex(buf, out, origin, 0xa9ea82);
            Tessellator.getInstance().draw();
            GL11.glPointSize(5 * scale);
            buf.begin(GL11.GL_POINTS, DefaultVertexFormats.POSITION_COLOR);
            vertex(buf, in, origin, 0xffab65); vertex(buf, out, origin, 0xa9ea82);
            Tessellator.getInstance().draw();
            GL11.glPointSize(6 * scale);
            buf.begin(GL11.GL_POINTS, DefaultVertexFormats.POSITION_COLOR);
            vertex(buf, p, origin, 0xffdf63);
            Tessellator.getInstance().draw();
        }
        GL11.glPointSize(1);
        GlStateManager.enableDepth();
        GlStateManager.popMatrix();
    }

    static void vertex(BufferBuilder buf, Vec3d v, Vec3d origin, int color) {
        buf.pos(v.x - origin.x, v.y - origin.y, v.z - origin.z)
                .color(color >> 16, (color >> 8) & 255, color & 255, 255).endVertex();
    }

    private void drawBlocks(EditorModel m, BlockPos anchor) {
        World world = Minecraft.getMinecraft().world;
        long interval = world.getTotalWorldTime() / 5;
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        GlStateManager.enablePolygonOffset();
        GlStateManager.doPolygonOffset(-1, -2);
        buf.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        if (cached == m.stroke.blocks && mask == m.mask && sample == m.maskBlock && material == m.material
                && (mask == Mask.OFF || interval == maskTick)) buf.setVertexState(mesh);
        else {
            cached = m.stroke.blocks;
            mask = m.mask;
            sample = m.maskBlock;
            material = m.material;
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
    }
}
