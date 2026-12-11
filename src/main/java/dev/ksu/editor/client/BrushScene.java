package dev.ksu.editor.client;

import dev.ksu.editor.tool.brush.BrushPlan;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import net.minecraft.init.Blocks;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.*;
import net.minecraft.world.biome.Biome;
import org.lwjgl.opengl.GL11;

/** Section meshes are replaceable independently, including when a later stamp changes an earlier cell. */
final class BrushScene {
    private final BrushPlan plan;
    private final Map<BlockPos,Section> sections = new LinkedHashMap<>();
    private final Set<Section> dirty = new LinkedHashSet<>();
    private Section working;
    private Mesh pending;

    BrushScene(BrushPlan plan) {
        this.plan = plan;
        plan.onChange(this::changed);
    }

    private static BlockPos section(int x,int y,int z) { return new BlockPos(x>>4,y>>4,z>>4); }

    private void changed(BlockPos p) {
        int x=p.getX(), y=p.getY(), z=p.getZ();
        BlockPos key = section(x,y,z);
        Section s = sections.computeIfAbsent(key,Section::new);
        s.cells.set((y&15)<<8 | (z&15)<<4 | (x&15),plan.blocks.containsKey(p) || plan.biomes.containsKey(p));
        dirty.add(s);
        // Geometry, connected textures and ambient occlusion can read across section borders.
        if (((x & 15)!=0 && (x & 15)!=15) && ((y & 15)!=0 && (y & 15)!=15) && ((z & 15)!=0 && (z & 15)!=15)) return;
        for (int a=(x-1)>>4;a<=(x+1)>>4;a++) for (int b=(y-1)>>4;b<=(y+1)>>4;b++)
            for (int c=(z-1)>>4;c<=(z+1)>>4;c++) {
                Section neighbor = sections.get(new BlockPos(a,b,c));
                if (neighbor!=null) dirty.add(neighbor);
            }
    }

    boolean advance(long deadline) {
        do {
            if (pending == null) {
                Iterator<Section> it = dirty.iterator();
                if (!it.hasNext()) return true;
                working = it.next();
                it.remove();
                pending = new Mesh(working);
            }
            if (!pending.advance(deadline)) return false;
            if (working.mesh != null) working.mesh.close();
            working.mesh = pending;
            working = null;
            pending = null;
        } while (System.nanoTime()<deadline);
        return dirty.isEmpty();
    }

    void draw(Vec3d camera) {
        GlStateManager.enablePolygonOffset();
        GlStateManager.doPolygonOffset(-1,-2);
        Frustum view = new Frustum();
        view.setPosition(camera.x,camera.y,camera.z);
        for (Section s : sections.values()) {
            Mesh mesh = s.mesh != null ? s.mesh : s == working ? pending : null;
            if (mesh == null || (!mesh.models.hasTiles() && !view.isBoundingBoxInFrustum(s.bounds))) continue;
            GlStateManager.pushMatrix();
            GlStateManager.translate(s.origin.getX()-camera.x,s.origin.getY()-camera.y,s.origin.getZ()-camera.z);
            if (mesh.faces != 0) GlStateManager.callList(mesh.faces);
            if (mesh.started) mesh.models.draw();
            GlStateManager.popMatrix();
        }
        GlStateManager.disablePolygonOffset();
        GlStateManager.doPolygonOffset(0,0);
        for (Entity entity : plan.removed.values()) {
            AxisAlignedBB box = entity.getEntityBoundingBox().offset(-camera.x,-camera.y,-camera.z);
            RenderGlobal.renderFilledBox(box,1,.29f,.22f,.20f);
            RenderGlobal.drawSelectionBoundingBox(box,1,.29f,.22f,.8f);
        }
        for (BrushPlan.Drop drop : plan.drops)
            RenderGlobal.renderFilledBox(new AxisAlignedBB(drop.pos).shrink(.27).offset(-camera.x,-camera.y,-camera.z),1,.78f,.25f,.5f);
    }

    void close() {
        plan.onChange(null);
        if (pending != null) pending.close();
        for (Section s : sections.values()) if (s.mesh != null) s.mesh.close();
    }

    private final class Section {
        final BlockPos origin;
        final AxisAlignedBB bounds;
        final BitSet cells = new BitSet();
        Mesh mesh;
        Section(BlockPos key) {
            origin = new BlockPos(key.getX()<<4,key.getY()<<4,key.getZ()<<4);
            bounds = new AxisAlignedBB(origin,origin.add(16,16,16)).grow(1);
        }
    }

    private final class Mesh {
        final BlockPos origin;
        final GhostModels models = new GhostModels();
        BrushRenderLayout layout;
        List<BrushRenderLayout.Part> parts;
        int faces;
        boolean started;
        final Map<BlockPos,Integer> biomes = new HashMap<>();

        Mesh(Section s) {
            origin = s.origin;
            for (int n=s.cells.nextSetBit(0);n>=0;n=s.cells.nextSetBit(n+1)) {
                BlockPos p=origin.add(n&15,n>>8,(n>>4)&15);
                BrushPlan.Cell cell = plan.blocks.get(p);
                if (cell != null) models.put(p,cell.state,cell.tile);
                Integer biome = plan.biomes.get(p);
                if (biome != null) biomes.put(p,biome);
            }
            layout = models.prepareBrushLayout(plan);
        }

        boolean advance(long deadline) {
            if (layout != null) {
                parts = layout.completed();
                if (parts == null) return false;
                layout = null;
                Tessellator tess = Tessellator.getInstance();
                BufferBuilder buf = tess.getBuffer();
                buf.begin(GL11.GL_QUADS,DefaultVertexFormats.POSITION_COLOR);
                for (BrushRenderLayout.Part part : parts) part.coloredFaces.forEach((p,mask) -> {
                    net.minecraft.block.state.IBlockState state = models.getBlockState(p);
                    int rgb = state.getBlock()==Blocks.AIR ? 0xec523c : BlockPreview.previewColor(state,Minecraft.getMinecraft().world,p);
                    for (EnumFacing side : EnumFacing.VALUES) if ((mask & (1<<side.ordinal()))!=0)
                        VoxelFace.emit(buf,p.subtract(origin),side,rgb>>16 & 255,rgb>>8 & 255,rgb & 255,140);
                });
                biomes.forEach((p,id) -> {
                    int rgb = Biome.getBiome(id).getGrassColorAtPos(p);
                    VoxelFace.emit(buf,p.subtract(origin),EnumFacing.UP,rgb>>16 & 255,rgb>>8 & 255,rgb & 255,170);
                });
                faces = BlockPreview.upload(tess);
            }
            models.advanceBrush(origin,parts,deadline);
            started = true;
            if (!models.complete()) return false;
            parts = null;
            models.finishSection();
            return true;
        }

        void close() {
            if (layout!=null) layout.cancel();
            if (faces!=0) GLAllocation.deleteDisplayLists(faces);
            models.releaseBrush();
        }
    }
}
