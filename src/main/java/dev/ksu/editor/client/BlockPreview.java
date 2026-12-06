package dev.ksu.editor.client;

import dev.ksu.editor.tool.Mask;
import dev.ksu.editor.tool.brush.BrushPlan;
import java.util.HashSet;
import net.minecraft.init.Blocks;
import net.minecraft.world.biome.Biome;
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
import net.minecraft.entity.Entity;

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
    private Set<Integer> sample;
    private IBlockState material;
    private boolean airOnly;
    private long maskTick;
    private BufferBuilder.State mesh;

    static int previewColor(IBlockState state, World world, BlockPos pos) {
        try { return state.getMapColor(world, pos).colorValue; }
        catch (IllegalArgumentException incompatibleVariant) { return state.getMaterial().getMaterialMapColor().colorValue; }
    }

    private BrushPlan cachedPlan;
    private int brushFaces;
    private GhostModels brushModels, pathModels;

    /** Finish the current batch and cache its draw command in the OpenGL compatibility context. */
    static int upload(Tessellator tess) {
        BufferBuilder buf = tess.getBuffer();
        if (buf.getVertexCount() == 0) {
            buf.finishDrawing();
            buf.reset();
            return 0;
        }
        int list = GLAllocation.generateDisplayLists(1);
        GL11.glNewList(list,GL11.GL_COMPILE);
        try {
            try { tess.draw(); }
            finally { GL11.glEndList(); }
        } catch (RuntimeException failure) {
            GLAllocation.deleteDisplayLists(list);
            throw failure;
        }
        return list;
    }

    void releaseBrush() {
        if (brushModels != null) brushModels.releaseBrush();
        brushModels = null;
        cachedPlan = null;
        if (brushFaces != 0) {
            GLAllocation.deleteDisplayLists(brushFaces);
            brushFaces = 0;
        }
    }

    void clear() {
        cached = null;
        mesh = null;
        releaseBrush();
        pathModels = null;
    }

    void draw(BrushPlan plan, BlockPos anchor, Vec3d camera) {
        World world = Minecraft.getMinecraft().world;
        GlStateManager.pushMatrix();
        GlStateManager.translate(anchor.getX()-camera.x, anchor.getY()-camera.y, anchor.getZ()-camera.z);
        GlStateManager.enablePolygonOffset();
        GlStateManager.doPolygonOffset(-1,-2);
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        if (cachedPlan != plan) {
            releaseBrush();
            buf.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
            brushModels = plan.blocks.isEmpty() ? null : new GhostModels();
            plan.blocks.forEach((pos,cell) -> {
                if (brushModels != null) {
                    brushModels.put(pos,cell.state,cell.tile);
                    if (GhostModels.renders(cell.state)) return;
                }
                boolean remove = cell.state.getBlock() == Blocks.AIR;
                int color = remove ? 0xec523c : previewColor(cell.state,world,pos);
                BlockPos local = pos.subtract(anchor);
                for (EnumFacing face : EnumFacing.VALUES) {
                    BrushPlan.Cell neighbor = plan.blocks.get(pos.offset(face));
                    if (neighbor != null && (neighbor.state.getBlock() == Blocks.AIR) == remove) continue;
                    VoxelFace.emit(buf,local,face,color >> 16 & 255,color >> 8 & 255,color & 255,140);
                }
            });
            plan.biomes.forEach((pos,id) -> {
                int color = Biome.getBiome(id).getGrassColorAtPos(pos);
                VoxelFace.emit(buf,pos.subtract(anchor),EnumFacing.UP,color >> 16 & 255,color >> 8 & 255,color & 255,170);
            });
            brushFaces = upload(tess);
            cachedPlan = plan;
        }
        if (brushFaces != 0) GlStateManager.callList(brushFaces);
        if (brushModels != null) {
            brushModels.advanceBrush(anchor);
            brushModels.draw();
        }
        GlStateManager.disablePolygonOffset();
        GlStateManager.doPolygonOffset(0,0);
        GlStateManager.popMatrix();
        for (Entity entity : plan.removed.values()) {
            AxisAlignedBB box = entity.getEntityBoundingBox().offset(-camera.x,-camera.y,-camera.z);
            RenderGlobal.renderFilledBox(box,1,.29f,.22f,.20f);
            RenderGlobal.drawSelectionBoundingBox(box,1,.29f,.22f,.8f);
        }
        for (BrushPlan.Drop drop : plan.drops)
            RenderGlobal.renderFilledBox(new AxisAlignedBB(drop.pos).shrink(.27).offset(-camera.x,-camera.y,-camera.z),1,.78f,.25f,.5f);
    }

    void draw(Set<BlockPos> cells, IBlockState fill, Mask filter, Set<Integer> maskBlocks, boolean fillOnly, BlockPos anchor, Vec3d camera) {
        if (cells.isEmpty() || fill == null) { clear(); return; }
        GlStateManager.pushMatrix();
        GlStateManager.translate(anchor.getX() - camera.x, anchor.getY() - camera.y, anchor.getZ() - camera.z);
        World world = Minecraft.getMinecraft().world;
        long interval = world.getTotalWorldTime() / 5;
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        GlStateManager.enablePolygonOffset();
        GlStateManager.doPolygonOffset(-1, -2);
        buf.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        if (cached == cells && anchor.equals(meshOrigin) && mask == filter && sample == maskBlocks && material == fill
                && airOnly == fillOnly && interval == maskTick) buf.setVertexState(mesh);
        else {
            cached = cells;
            meshOrigin = anchor;
            mask = filter;
            sample = maskBlocks;
            material = fill;
            airOnly = fillOnly;
            maskTick = interval;
            Set<BlockPos> visible = cached;
            if (mask != Mask.OFF || airOnly) {
                visible = new HashSet<>();
                for (BlockPos p : cached)
                    if ((!airOnly || world.isAirBlock(p)) && mask.accepts(world.getBlockState(p), sample)) visible.add(p);
            }
            pathModels = GhostModels.detailed(visible.size()) && GhostModels.renders(material) ? new GhostModels() : null;
            int color = previewColor(material, world, anchor);
            for (BlockPos p : visible) {
                if (pathModels != null) { pathModels.put(p,material,null); continue; }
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
            if (pathModels != null) pathModels.bake(anchor);
        }
        tess.draw();
        if (pathModels != null) pathModels.draw();
        GlStateManager.disablePolygonOffset();
        GlStateManager.doPolygonOffset(0, 0);
        GlStateManager.popMatrix();
    }
}
