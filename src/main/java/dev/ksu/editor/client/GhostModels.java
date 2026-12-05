package dev.ksu.editor.client;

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
    private final World world = Minecraft.getMinecraft().world;
    private final Map<BlockPos,IBlockState> states = new HashMap<>();
    private final Map<BlockPos,TileEntity> tiles = new HashMap<>();
    private BufferBuilder.State mesh;
    private BlockPos origin;
    private boolean fallback;
    private final java.util.Set<BlockPos> tileFallback = new java.util.HashSet<>();

    static boolean detailed(int size) {
        return size > 0 && size <= Math.min(2048,Math.max(64,BlockPreview.budget()/32));
    }

    static boolean renders(IBlockState state) {
        EnumBlockRenderType type = state.getRenderType();
        return type != EnumBlockRenderType.INVISIBLE;
    }

    void put(BlockPos pos,IBlockState state,net.minecraft.nbt.NBTTagCompound tile) {
        states.put(pos,state);
        if (!state.getBlock().hasTileEntity(state)) return;
        try {
            TileEntity preview = state.getBlock().createTileEntity(world,state);
            if (preview != null) {
                preview.setWorld(world);
                preview.setPos(pos);
                if (tile != null) preview.readFromNBT(dev.ksu.editor.structure.StructureData.at(tile,pos));
                tiles.put(pos,preview);
            } else if (state.getRenderType()==EnumBlockRenderType.ENTITYBLOCK_ANIMATED) tileFallback.add(pos);
        } catch (RuntimeException unavailable) {
            if (state.getRenderType()==EnumBlockRenderType.ENTITYBLOCK_ANIMATED) tileFallback.add(pos);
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

    /** The caller has translated into anchor space and enabled blending. */
    void draw() {
        if (fallback) {
            states.forEach((pos,state) -> { if (renders(state)) drawBounds(pos,state); });
            return;
        }
        if (mesh == null && tiles.isEmpty() && tileFallback.isEmpty()) return;
        Minecraft mc = Minecraft.getMinecraft();
        GlStateManager.enableTexture2D();
        mc.getTextureManager().bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
        mc.entityRenderer.enableLightmap();
        GL14.glBlendColor(1,1,1,.57f);
        GlStateManager.tryBlendFuncSeparate(org.lwjgl.opengl.EXTBlendColor.GL_CONSTANT_ALPHA_EXT,org.lwjgl.opengl.EXTBlendColor.GL_ONE_MINUS_CONSTANT_ALPHA_EXT,GL11.GL_ONE,GL11.GL_ZERO);
        try {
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
        return planned == null ? world.getBlockState(pos) : planned;
    }
    public TileEntity getTileEntity(BlockPos pos) { return states.containsKey(pos) ? tiles.get(pos) : world.getTileEntity(pos); }
    public boolean isAirBlock(BlockPos pos) { IBlockState s=getBlockState(pos); return s.getBlock().isAir(s,this,pos); }
    public int getCombinedLight(BlockPos pos,int minimum) { return world.getCombinedLight(pos,minimum); }
    public Biome getBiome(BlockPos pos) { return world.getBiome(pos); }
    public int getStrongPower(BlockPos pos,EnumFacing side) { return getBlockState(pos).getStrongPower(this,pos,side); }
    public WorldType getWorldType() { return world.getWorldType(); }
    public boolean isSideSolid(BlockPos pos,EnumFacing side,boolean fallback) { return getBlockState(pos).isSideSolid(this,pos,side); }
}
