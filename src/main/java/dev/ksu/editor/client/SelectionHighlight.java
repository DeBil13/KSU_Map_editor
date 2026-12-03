package dev.ksu.editor.client;

import dev.ksu.editor.tool.Box;
import dev.ksu.editor.tool.shape.BrushShape;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.util.EnumFacing;
import java.util.List;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.math.*;
import net.minecraft.world.World;
import org.lwjgl.opengl.GL11;

/** Cache exposed block geometry per visible chunk section. Build it incrementally across frames. */
final class SelectionHighlight {
    private final Map<BlockPos, Section> sections = new HashMap<>();
    private Box last;

    private static final class Section {
        long refreshed = Long.MIN_VALUE;
        final List<AxisAlignedBB> parts = new ArrayList<>();
    }

    void draw(Box region, Vec3d camera) {
        Minecraft mc = Minecraft.getMinecraft();
        World world = mc.world;
        volume(region, camera);
        if (last == null || !last.min.equals(region.min) || !last.max.equals(region.max)
                || last.volume.shape != region.volume.shape || last.volume.axis != region.volume.axis) sections.clear();
        last = region;
        int range = mc.gameSettings.renderDistanceChunks + 1;
        int cx = MathHelper.floor(camera.x) >> 4, cz = MathHelper.floor(camera.z) >> 4;
        Frustum view = new Frustum();
        view.setPosition(camera.x, camera.y, camera.z);
        Set<BlockPos> visible = new HashSet<>();
        List<BlockPos> dirty = new ArrayList<>();
        long now = world.getTotalWorldTime();
        for (int x = Math.max(cx - range, region.min.getX() >> 4); x <= Math.min(cx + range, region.max.getX() >> 4); x++) {
            for (int z = Math.max(cz - range, region.min.getZ() >> 4); z <= Math.min(cz + range, region.max.getZ() >> 4); z++) {
                if (!world.isBlockLoaded(new BlockPos(x << 4, 0, z << 4), false)) continue;
                for (int y = region.min.getY() >> 4; y <= region.max.getY() >> 4; y++) {
                    BlockPos start = new BlockPos(x << 4, y << 4, z << 4);
                    if (!view.isBoundingBoxInFrustum(new AxisAlignedBB(start, start.add(16, 16, 16)))) continue;
                    visible.add(start);
                    Section section = sections.computeIfAbsent(start, key -> new Section());
                    if (section.refreshed < now - 10) dirty.add(start);
                }
            }
        }
        sections.keySet().retainAll(visible);
        dirty.sort(Comparator.<BlockPos>comparingLong(pos -> sections.get(pos).refreshed)
                .thenComparingDouble(pos -> pos.distanceSq(camera.x, camera.y, camera.z)));
        long deadline = System.nanoTime() + 2_500_000L;
        for (BlockPos start : dirty) {
            Section section = sections.get(start);
            rebuild(section.parts, region, start, world);
            section.refreshed = now;
            if (System.nanoTime() >= deadline) break;
        }
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        for (Section section : sections.values()) {
            if (section.parts.isEmpty()) continue;
            buf.begin(GL11.GL_TRIANGLE_STRIP, DefaultVertexFormats.POSITION_COLOR);
            for (AxisAlignedBB part : section.parts) {
                AxisAlignedBB b = part.offset(-camera.x, -camera.y, -camera.z);
                RenderGlobal.addChainedFilledBoxVertices(buf, b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ, .21f, .89f, .79f, .31f);
            }
            tess.draw();
        }
    }

    private static void rebuild(List<AxisAlignedBB> parts, Box region, BlockPos start, World world) {
        parts.clear();
        BlockPos lo = new BlockPos(Math.max(region.min.getX(), start.getX()), Math.max(region.min.getY(), start.getY()),
                Math.max(region.min.getZ(), start.getZ()));
        BlockPos hi = new BlockPos(Math.min(region.max.getX(), start.getX() + 15), Math.min(region.max.getY(), start.getY() + 15),
                Math.min(region.max.getZ(), start.getZ() + 15));
        if (world.getChunk(start).isEmptyBetween(lo.getY(), hi.getY())) return;
        AxisAlignedBB bounds = new AxisAlignedBB(lo, hi.add(1, 1, 1)).grow(1);
        for (BlockPos pos : BlockPos.getAllInBox(lo, hi)) {
            if (!region.contains(pos) || world.isAirBlock(pos)) continue;
            IBlockState state = world.getBlockState(pos);
            if (state.isOpaqueCube() && enclosed(world, region, pos)) continue;
            int before = parts.size();
            state.addCollisionBoxToList(world, pos, bounds, parts, null, false);
            if (parts.size() == before) {
                AxisAlignedBB selected = state.getSelectedBoundingBox(world, pos);
                if (selected != null) parts.add(selected);
            }
            for (int i = before; i < parts.size(); i++) parts.set(i, parts.get(i).grow(.003));
        }
    }

    private static boolean enclosed(World world, Box region, BlockPos pos) {
        for (EnumFacing face : EnumFacing.VALUES) {
            BlockPos neighbor = pos.offset(face);
            if (!region.contains(neighbor) || !world.isBlockLoaded(neighbor, false) || !world.getBlockState(neighbor).isOpaqueCube()) return false;
        }
        return true;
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
