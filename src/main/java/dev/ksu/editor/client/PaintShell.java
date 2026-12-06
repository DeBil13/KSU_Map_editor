package dev.ksu.editor.client;

import dev.ksu.editor.tool.Limits;
import dev.ksu.editor.tool.Mask;
import dev.ksu.editor.tool.ToolSettings;
import dev.ksu.editor.tool.brush.BrushRegion;
import dev.ksu.editor.tool.shape.ShapeVolume;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import net.minecraft.block.Block;
import net.minecraftforge.client.model.PerspectiveMapWrapper;
import net.minecraftforge.common.property.IExtendedBlockState;
import net.minecraftforge.client.model.ModelLoader;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.SimpleBakedModel;
import net.minecraft.client.renderer.block.model.IBakedModel;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.lwjgl.opengl.GL11;
import static dev.ksu.editor.tool.ToolParameters.*;
import static dev.ksu.editor.tool.brush.BrushOptions.*;

/** A solid replacement has no visible internal faces, including where the material was already present. */
final class PaintShell {
    private FaceMesh[] faces;
    private IBakedModel modelKey;
    private IBlockState material;
    private String form;
    private int radius, axis, cone, lowY, highY;
    private BlockPos origin;

    boolean build(EditorModel model, ToolSettings s, BrushRegion region, PreviewWorldChanges changes) {
        IBlockState state = model.material;
        if (!mode(s,"paint") || model.selection != null || model.mask != Mask.OFF || !model.brush.assets.materials.isEmpty()
                || s.get(FILL_ONLY) || s.get(PAINT_ON_BLOCKS) || s.get(STRENGTH)!=100 || s.get(FEATHER)!=0
                || s.get(MIN_SLOPE)!=0 || s.get(MAX_SLOPE)!=90 || !s.get(MIRROR).equals("none")
                || !model.limits.blocks.unrestricted() || model.limits.get(Limits.BLOCKS)!=0 || model.limits.get(Limits.BRUSH_WORK)!=0
                || state == null || !state.isFullCube() || !state.isOpaqueCube() || state.getBlock().hasTileEntity(state)
                || state.getBlock().getRenderLayer()!=BlockRenderLayer.SOLID) return false;

        Minecraft mc = Minecraft.getMinecraft();
        IBakedModel baked = mc.getBlockRendererDispatcher().getModelForState(state);
        ShapeVolume shape = region.outline();
        BlockPos min = new BlockPos(shape.x0,Math.max(0,shape.y0),shape.z0);
        BlockPos max = new BlockPos(shape.x1,Math.min(255,shape.y1),shape.z1);
        World world = mc.world;
        if (region.center.getY()<0 || region.center.getY()>255 || !world.isAreaLoaded(min.add(-1,0,-1),max.add(1,0,1),false)) return false;

        int bottom = min.getY()-region.center.getY(), top = max.getY()-region.center.getY();
        int nextRadius = s.get(RADIUS);
        String nextForm = s.get(FORM);
        origin = region.center;
        if (faces == null || modelKey != baked || material != state || radius != nextRadius || !nextForm.equals(form)
                || axis != region.axis || cone != region.coneDirection || lowY != bottom || highY != top) {
            clear();
            try {
                faces = template(baked,state);
            } catch (RuntimeException incompatibleModel) {
                // Some resource packs and mods provide geometry only through the full dispatcher.
                return false;
            }
            if (faces == null) return false;
            region.visitFaces((pos,side) -> faces[side.ordinal()].offsets.add(pos.subtract(origin)));
            modelKey = baked;
            material = state;
            radius = nextRadius;
            form = nextForm;
            axis = region.axis;
            cone = region.coneDirection;
            lowY = bottom;
            highY = top;
        }
        changes.include(min);
        changes.include(max);
        for (FaceMesh face : faces) face.update(world,origin,state);
        return true;
    }

    private static FaceMesh[] template(IBakedModel baked, IBlockState state) {
        // Forge wraps ordinary JSON block models to provide item transforms and animation overrides.
        boolean vanillaJson = baked instanceof PerspectiveMapWrapper
                && baked.getClass().getName().startsWith(ModelLoader.class.getName() + "$VanillaModelWrapper$");
        if (state instanceof IExtendedBlockState || !(baked.getClass()==SimpleBakedModel.class || vanillaJson)
                || baked == Minecraft.getMinecraft().getBlockRendererDispatcher().getBlockModelShapes().getModelManager().getMissingModel()
                || state.getBlock().getOffsetType()!=Block.EnumOffsetType.NONE || !baked.getQuads(state,null,0).isEmpty()) return null;
        // Derived properties such as snowy sides need Minecraft's per-position model lookup.
        Block block = state.getBlock();
        if (block.getBlockState().getValidStates().size()>16) return null;
        for (IBlockState variant : block.getBlockState().getValidStates())
            if (block.getStateFromMeta(block.getMetaFromState(variant)) != variant) return null;
        FaceMesh[] result = new FaceMesh[EnumFacing.VALUES.length];
        for (EnumFacing side : EnumFacing.VALUES) {
            List<BakedQuad> quads = baked.getQuads(state,side,0);
            if (quads.size()!=1) return null;
            BakedQuad quad = quads.get(0);
            if (quad.hasTintIndex() || !DefaultVertexFormats.ITEM.equals(quad.getFormat())) return null;
            int stride = quad.getFormat().getIntegerSize(), uv = quad.getFormat().getUvOffsetById(0)/4;
            int[] data = quad.getVertexData();
            FaceMesh face = new FaceMesh(side);
            int corners = 0;
            for (int i=0;i<4;i++) {
                int corner = 0;
                for (int j=0;j<3;j++) {
                    float coord = Float.intBitsToFloat(data[i*stride+j]);
                    if (coord!=0 && coord!=1 || j==side.getAxis().ordinal() && coord!=(side.getAxisDirection().getOffset()+1)/2)
                        return null;
                    corner |= (int)coord << j;
                    face.vertices[5*i+j] = coord;
                }
                corners |= 1 << corner;
                face.vertices[5*i+3] = Float.intBitsToFloat(data[i*stride+uv]);
                face.vertices[5*i+4] = Float.intBitsToFloat(data[i*stride+uv+1]);
            }
            if (Integer.bitCount(corners)!=4) return null;
            result[side.ordinal()] = face;
        }
        return result;
    }

    /** Keep each direction independently: crossing the ground need not re-upload the top of a cube. */
    private static final class FaceMesh {
        final EnumFacing side;
        final List<BlockPos> offsets = new ArrayList<>();
        final float[] vertices = new float[20];
        final BitSet visible = new BitSet(), next = new BitSet();
        int list;

        FaceMesh(EnumFacing side) { this.side = side; }

        void update(World world, BlockPos origin, IBlockState state) {
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            next.clear();
            for (int n=0;n<offsets.size();n++) {
                BlockPos delta = offsets.get(n);
                pos.setPos(origin.getX()+delta.getX(),origin.getY()+delta.getY(),origin.getZ()+delta.getZ());
                if (world.getBlockState(pos)!=state && !world.getBlockState(pos.move(side)).isOpaqueCube()) next.set(n);
            }
            if (visible.equals(next)) return;
            visible.clear();
            visible.or(next);
            release();
            if (visible.isEmpty()) return;
            Tessellator tess = Tessellator.getInstance();
            BufferBuilder buf = tess.getBuffer();
            buf.begin(GL11.GL_QUADS,DefaultVertexFormats.POSITION_TEX_COLOR);
            int shade = side==EnumFacing.UP ? 255 : side==EnumFacing.DOWN ? 140 : side.getAxis()==EnumFacing.Axis.X ? 170 : 210;
            for (int n=visible.nextSetBit(0); n>=0; n=visible.nextSetBit(n+1)) {
                BlockPos p = offsets.get(n);
                for (int i=0;i<20;i+=5)
                    buf.pos(p.getX()+vertices[i],p.getY()+vertices[i+1],p.getZ()+vertices[i+2])
                            .tex(vertices[i+3],vertices[i+4]).color(shade,shade,shade,145).endVertex();
            }
            list = BlockPreview.upload(tess);
        }

        void release() {
            if (list!=0) GLAllocation.deleteDisplayLists(list);
            list = 0;
        }
    }

    void draw(Vec3d camera) {
        if (faces==null) return;
        GlStateManager.pushMatrix();
        GlStateManager.translate(origin.getX()-camera.x,origin.getY()-camera.y,origin.getZ()-camera.z);
        GlStateManager.enableTexture2D();
        Minecraft.getMinecraft().getTextureManager().bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
        GlStateManager.enablePolygonOffset();
        GlStateManager.doPolygonOffset(-1,-2);
        for (FaceMesh face : faces) if (face.list!=0) GlStateManager.callList(face.list);
        GlStateManager.doPolygonOffset(0,0);
        GlStateManager.disablePolygonOffset();
        GlStateManager.disableTexture2D();
        GlStateManager.popMatrix();
    }

    void clear() {
        if (faces!=null) for (FaceMesh face : faces) face.release();
        faces=null;
        modelKey=null;
        material=null;
    }
}
