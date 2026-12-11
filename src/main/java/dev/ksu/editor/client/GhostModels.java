package dev.ksu.editor.client;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.*;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.*;
import net.minecraft.world.biome.Biome;
import net.minecraftforge.client.ForgeHooksClient;
import net.minecraftforge.client.MinecraftForgeClient;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

/** Bakes ordinary block and fluid meshes against the proposed neighbouring states. */
final class GhostModels implements IBlockAccess {
    private dev.ksu.editor.tool.brush.BrushPlan scene;
    private final World world = Minecraft.getMinecraft().world;
    private final Map<BlockPos,IBlockState> states = new HashMap<>();
    private final Map<BlockPos,TileEntity> tiles = new HashMap<>();
    private final Map<BlockPos,TileEntity> adjacentTiles = new HashMap<>();
    private BufferBuilder.State mesh;
    private BlockPos origin;
    private boolean fallback;
    private final List<Integer> brushLists = new ArrayList<>();
    private int partIndex;
    private Iterator<BlockPos> cursor;
    private int layerIndex;
    private static final BlockRenderLayer[] LAYERS = BlockRenderLayer.values();
    private final java.util.Set<BlockPos> tileFallback = new java.util.HashSet<>();

    static boolean detailedStructure(int size) {
        return size > 0 && (PreviewConfig.structureModelCells == 0 || size <= PreviewConfig.structureModelCells);
    }

    static boolean renders(IBlockState state) {
        EnumBlockRenderType type = state.getRenderType();
        return type != EnumBlockRenderType.INVISIBLE;
    }

    void put(BlockPos pos,IBlockState state,net.minecraft.nbt.NBTTagCompound tile) {
        states.put(pos,state);
        if (!state.getBlock().hasTileEntity(state)) return;
        TileEntity preview = previewTile(pos,state,tile);
        if (preview != null) tiles.put(pos,preview);
        else if (state.getRenderType()==EnumBlockRenderType.ENTITYBLOCK_ANIMATED) tileFallback.add(pos);
    }

    private TileEntity previewTile(BlockPos pos,IBlockState state,net.minecraft.nbt.NBTTagCompound tile) {
        try {
            TileEntity preview = state.getBlock().createTileEntity(world,state);
            if (preview != null) {
                preview.setWorld(world);
                preview.setPos(pos);
                if (tile != null) preview.readFromNBT(dev.ksu.editor.structure.StructureData.at(tile,pos));
            }
            return preview;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    void bake(BlockPos anchor) {
        origin = anchor;
        if (states.isEmpty()) return;
        BufferBuilder buf = new BufferBuilder(8192);
        buf.begin(GL11.GL_QUADS,DefaultVertexFormats.BLOCK);
        buf.setTranslation(-anchor.getX(),-anchor.getY(),-anchor.getZ());
        BlockRenderLayer previous = MinecraftForgeClient.getRenderLayer();
        try {
            BlockRendererDispatcher renderer = Minecraft.getMinecraft().getBlockRendererDispatcher();
            for (BlockRenderLayer layer : BlockRenderLayer.values()) {
                ForgeHooksClient.setRenderLayer(layer);
                states.forEach((pos,state) -> {
                    EnumBlockRenderType type = state.getRenderType();
                    if ((type == EnumBlockRenderType.MODEL || type == EnumBlockRenderType.LIQUID) && state.getBlock().canRenderInLayer(state,layer))
                        renderer.renderBlock(state,pos,this,buf);
                });
            }
            if (buf.getVertexCount() > 0) mesh = buf.getVertexState();
        } catch (RuntimeException unavailable) {
            // Some models require a live tile or a specific chunk implementation for rendering.
            fallback = true;
        } finally {
            ForgeHooksClient.setRenderLayer(previous);
            buf.finishDrawing();
        }
    }

    BrushRenderLayout prepareBrushLayout(dev.ksu.editor.tool.brush.BrushPlan plan) {
        scene = plan;
        return new BrushRenderLayout(states,plan);
    }

    // Build only on the render thread: baked models and modded tiles may access the live world.
    // Each completed slice can be drawn while the remaining layers are still being prepared.
    void advanceBrush(BlockPos anchor,List<BrushRenderLayout.Part> parts,long deadline) {
        origin = anchor;
        if (fallback || layerIndex >= LAYERS.length || states.isEmpty()) return;
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        buf.begin(GL11.GL_QUADS,DefaultVertexFormats.BLOCK);
        buf.setTranslation(-anchor.getX(),-anchor.getY(),-anchor.getZ());
        BlockRenderLayer previous = MinecraftForgeClient.getRenderLayer();
        BlockRendererDispatcher renderer = Minecraft.getMinecraft().getBlockRendererDispatcher();
        try {
            while (layerIndex < LAYERS.length) {
                BlockRenderLayer layer = LAYERS[layerIndex];
                ForgeHooksClient.setRenderLayer(layer);
                while (partIndex < parts.size()) {
                    if (cursor == null) cursor = parts.get(partIndex).layers.get(layerIndex).iterator();
                    while (cursor.hasNext()) {
                        BlockPos pos = cursor.next();
                        renderer.renderBlock(states.get(pos),pos,this,buf);
                        if (System.nanoTime() >= deadline) return;
                    }
                    cursor = null;
                    partIndex++;
                }
                partIndex = 0;
                layerIndex++;
            }
        } catch (RuntimeException incompatibleModel) {
            fallback = true;
        } finally {
            buf.setTranslation(0,0,0);
            ForgeHooksClient.setRenderLayer(previous);
            if (fallback) {
                buf.finishDrawing();
                buf.reset();
            } else {
                int list = BlockPreview.upload(tess);
                if (list != 0) brushLists.add(list);
            }
        }
    }

    boolean hasTiles() { return !tiles.isEmpty(); }

    boolean complete() { return fallback || states.isEmpty() || layerIndex == LAYERS.length; }

    void finishSection() {
        if (!fallback) states.keySet().removeIf(p -> !tiles.containsKey(p) && !tileFallback.contains(p));
    }

    void releaseBrush() {
        for (int list : brushLists) GLAllocation.deleteDisplayLists(list);
        brushLists.clear();
    }

    /** The caller has translated into anchor space and enabled blending. */
    void draw() {
        if (fallback) {
            states.forEach((pos,state) -> { if (renders(state)) drawBounds(pos,state); });
            return;
        }
        if (mesh == null && brushLists.isEmpty() && tiles.isEmpty() && tileFallback.isEmpty()) return;
        Minecraft mc = Minecraft.getMinecraft();
        GlStateManager.enableTexture2D();
        mc.getTextureManager().bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
        mc.entityRenderer.enableLightmap();
        GL14.glBlendColor(1,1,1,.57f);
        GlStateManager.tryBlendFuncSeparate(org.lwjgl.opengl.EXTBlendColor.GL_CONSTANT_ALPHA_EXT,org.lwjgl.opengl.EXTBlendColor.GL_ONE_MINUS_CONSTANT_ALPHA_EXT,GL11.GL_ONE,GL11.GL_ZERO);
        try {
            for (int list : brushLists) GlStateManager.callList(list);
            if (mesh != null) {
                Tessellator tess = Tessellator.getInstance();
                tess.getBuffer().begin(GL11.GL_QUADS,DefaultVertexFormats.BLOCK);
                tess.getBuffer().setVertexState(mesh);
                tess.draw();
            }
            net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher renderer =
                    net.minecraft.client.renderer.tileentity.TileEntityRendererDispatcher.instance;
            tiles.forEach((pos,tile) -> {
                if (tileFallback.contains(pos)) return;
                if (renderer.getRenderer(tile) == null) {
                    if (states.get(pos).getRenderType()==EnumBlockRenderType.ENTITYBLOCK_ANIMATED) tileFallback.add(pos);
                    return;
                }
                BlockPos local = pos.subtract(origin);
                GlStateManager.pushMatrix();
                try { renderer.render(tile,local.getX(),local.getY(),local.getZ(),mc.getRenderPartialTicks(),.57f); }
                catch (RuntimeException unavailable) { tileFallback.add(pos); }
                finally { GlStateManager.popMatrix(); }
            });
        } finally {
            GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA,GL11.GL_ONE_MINUS_SRC_ALPHA,GL11.GL_ONE,GL11.GL_ZERO);
            GL14.glBlendColor(0,0,0,0);
            mc.entityRenderer.disableLightmap();
            GlStateManager.disableTexture2D();
            GlStateManager.disableLighting();
            GlStateManager.color(1,1,1,1);
        }
        for (BlockPos pos : tileFallback) drawBounds(pos,states.get(pos));
    }

    private void drawBounds(BlockPos pos,IBlockState state) {
        net.minecraft.util.math.AxisAlignedBB box;
        try { box = state.getBoundingBox(this,pos); }
        catch (RuntimeException unavailable) { box = net.minecraft.block.Block.FULL_BLOCK_AABB; }
        if (box != null) RenderGlobal.drawSelectionBoundingBox(box.offset(pos.subtract(origin)),.65f,.88f,1f,.75f);
    }

    public IBlockState getBlockState(BlockPos pos) {
        IBlockState planned = states.get(pos);
        if (planned == null && scene != null) {
            IBlockState neighbor = scene.stateAt(pos);
            if (neighbor != null) return neighbor;
        }
        return planned == null ? world.getBlockState(pos) : planned;
    }
    public TileEntity getTileEntity(BlockPos pos) {
        if (states.containsKey(pos)) return tiles.get(pos);
        if (scene == null || scene.stateAt(pos)==null) return world.getTileEntity(pos);
        dev.ksu.editor.tool.brush.BrushPlan.Cell cell = scene.blocks.get(pos);
        if (cell == null || !cell.state.getBlock().hasTileEntity(cell.state)) return null;
        return adjacentTiles.computeIfAbsent(pos.toImmutable(),key -> previewTile(key,cell.state,cell.tile));
    }
    public boolean isAirBlock(BlockPos pos) { IBlockState s=getBlockState(pos); return s.getBlock().isAir(s,this,pos); }
    public int getCombinedLight(BlockPos pos,int minimum) { return world.getCombinedLight(pos,minimum); }
    public Biome getBiome(BlockPos pos) { return world.getBiome(pos); }
    public int getStrongPower(BlockPos pos,EnumFacing side) { return getBlockState(pos).getStrongPower(this,pos,side); }
    public WorldType getWorldType() { return world.getWorldType(); }
    public boolean isSideSolid(BlockPos pos,EnumFacing side,boolean fallback) { return getBlockState(pos).isSideSolid(this,pos,side); }
}
