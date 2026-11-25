package dev.ksu.editor.client;

import dev.ksu.editor.tool.Box;
import dev.ksu.editor.tool.shape.BrushShape;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.math.*;
import net.minecraft.world.World;
import org.lwjgl.opengl.GL11;

/** The full volume remains visible even when per-block detail is limited to the inspected area. */
final class SelectionHighlight {
    private final List<AxisAlignedBB> parts = new ArrayList<>();
    private Box last;
    private BlockPos window;
    private long tick;

    void draw(Box region, BlockPos target, Vec3d camera) {
        World world = Minecraft.getMinecraft().world;
        volume(region, camera);
        BlockPos focus = target == null ? new BlockPos(camera) : target;
        boolean detailed = !region.exceedsVolume(4096);
        BlockPos center = detailed ? region.min : new BlockPos(
                MathHelper.clamp(focus.getX(), region.min.getX(), region.max.getX()),
                MathHelper.clamp(focus.getY(), region.min.getY(), region.max.getY()),
                MathHelper.clamp(focus.getZ(), region.min.getZ(), region.max.getZ()));
        long now = world.getTotalWorldTime() / 5;
        if (now != tick || !center.equals(window) || last == null || !last.min.equals(region.min)
                || !last.max.equals(region.max) || last.volume.shape != region.volume.shape || last.volume.axis != region.volume.axis) {
            window = center;
            last = region;
            tick = now;
            parts.clear();
            BlockPos lo = detailed ? region.min : new BlockPos(Math.max(region.min.getX(), center.getX() - 7),
                    Math.max(region.min.getY(), center.getY() - 7), Math.max(region.min.getZ(), center.getZ() - 7));
            BlockPos hi = detailed ? region.max : new BlockPos(Math.min(region.max.getX(), center.getX() + 7),
                    Math.min(region.max.getY(), center.getY() + 7), Math.min(region.max.getZ(), center.getZ() + 7));
            AxisAlignedBB bounds = new AxisAlignedBB(lo, hi.add(1, 1, 1)).grow(1);
            for (BlockPos pos : BlockPos.getAllInBox(lo, hi)) {
                if (!region.contains(pos) || !world.isBlockLoaded(pos, false) || world.isAirBlock(pos)) continue;
                IBlockState state = world.getBlockState(pos);
                int before = parts.size();
                state.addCollisionBoxToList(world, pos, bounds, parts, null, false);
                if (parts.size() == before) {
                    AxisAlignedBB selected = state.getSelectedBoundingBox(world, pos);
                    if (selected != null) parts.add(selected);
                }
            }
        }
        if (parts.isEmpty()) return;
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        buf.begin(GL11.GL_TRIANGLE_STRIP, DefaultVertexFormats.POSITION_COLOR);
        for (AxisAlignedBB part : parts) {
            AxisAlignedBB b = part.grow(.003).offset(-camera.x, -camera.y, -camera.z);
            RenderGlobal.addChainedFilledBoxVertices(buf, b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ, .21f, .89f, .79f, .31f);
        }
        tess.draw();
    }

    private static void volume(Box region, Vec3d camera) {
        AxisAlignedBB box = new AxisAlignedBB(region.min, region.max.add(1, 1, 1)).offset(-camera.x, -camera.y, -camera.z);
        BrushShape shape = region.volume.shape;
        if (shape == BrushShape.CUBE || shape == BrushShape.SQUARE) {
            RenderGlobal.renderFilledBox(box.grow(.009), .2f, .75f, .9f, .09f);
            return;
        }
        Vec3d center = box.getCenter();
        double[] radius = {(box.maxX - box.minX) / 2, (box.maxY - box.minY) / 2, (box.maxZ - box.minZ) / 2};
        boolean sphere = shape == BrushShape.SPHERE;
        int bands = sphere ? 12 : 3, axis = region.volume.axis;
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        GlStateManager.disableCull();
        for (int j = 0; j < bands; j++) {
            buf.begin(GL11.GL_QUAD_STRIP, DefaultVertexFormats.POSITION_COLOR);
            for (int i = 0; i <= 32; i++) for (int side = 0; side < 2; side++) {
                int ring = j + side;
                double latitude = Math.PI * ((double) ring / bands - .5);
                double height = sphere ? Math.sin(latitude) : ring < 2 ? -1 : 1;
                double r = sphere ? Math.cos(latitude) : ring == 0 || ring == 3 ? 0 : 1;
                double u = r * Math.cos(i * Math.PI / 16), v = r * Math.sin(i * Math.PI / 16);
                buf.pos(center.x + radius[0] * (axis == 0 ? height : axis == 1 ? v : u),
                        center.y + radius[1] * (axis == 1 ? height : axis == 2 ? v : u),
                        center.z + radius[2] * (axis == 2 ? height : axis == 0 ? v : u)).color(.2f, .75f, .9f, .09f).endVertex();
            }
            tess.draw();
        }
        GlStateManager.enableCull();
    }
}
