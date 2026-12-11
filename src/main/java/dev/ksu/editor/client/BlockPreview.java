package dev.ksu.editor.client;

import dev.ksu.editor.tool.Mask;
import dev.ksu.editor.tool.brush.BrushPlan;
import java.util.Iterator;
import java.util.Set;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.util.math.*;
import net.minecraft.world.World;
import org.lwjgl.opengl.GL11;

/** Cached exposed faces for any tool that previews a single material in world cells. */
final class BlockPreview {
    static long budget() {
        return PreviewConfig.pathCells == 0 ? Long.MAX_VALUE : PreviewConfig.pathCells;
    }

    static final class Full extends RuntimeException {
        Full() { super(null, null, false, false); }
    }

    private Set<BlockPos> cached;
    private Mask mask;
    private Set<Integer> sample;
    private IBlockState material;
    private boolean airOnly, building;
    private World world;
    private Object resourceModel;
    private BrushPlan plan;
    private BrushScene scene;
    private Iterator<BlockPos> remaining;
    private final PreviewWorldChanges changes = new PreviewWorldChanges();

    static int previewColor(IBlockState state, World world, BlockPos pos) {
        try { return state.getMapColor(world, pos).colorValue; }
        catch (IllegalArgumentException incompatibleVariant) { return state.getMaterial().getMaterialMapColor().colorValue; }
    }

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

    void clear() {
        changes.attach(null);
        if (scene != null) scene.close();
        scene = null;
        plan = null;
        remaining = null;
        cached = null;
        building = false;
        world = null;
    }

    void draw(Set<BlockPos> cells, IBlockState fill, Mask filter, Set<Integer> maskBlocks, boolean fillOnly, BlockPos anchor, Vec3d camera) {
        if (cells.isEmpty() || fill == null) { clear(); return; }
        Minecraft mc = Minecraft.getMinecraft();
        Object resources = mc.getBlockRendererDispatcher().getBlockModelShapes().getModelManager().getMissingModel();
        if (cached != cells || filter != mask || maskBlocks != sample || fill != material || fillOnly != airOnly
                || mc.world != world || resources != resourceModel || (changes.dirty && !building)) {
            if (changes.dirty && !building && cached == cells) changes.logRestart("path",anchor,"world");
            clear();
            world = mc.world;
            resourceModel = resources;
            changes.attach(world);
            changes.reset(anchor);
            cached = cells;
            mask = filter;
            sample = maskBlocks;
            material = fill;
            airOnly = fillOnly;
            plan = new BrushPlan();
            scene = new BrushScene(plan);
            remaining = cells.iterator();
            building = true;
        }
        if (building) {
            if (PreviewConfig.lowMemory()) {
                scene.close();
                scene = null;
                plan = null;
                remaining = null;
                building = false;
                return;
            }
            long start = System.nanoTime(), budget = PreviewConfig.frameMillis * 1_000_000L;
            while (remaining.hasNext()) {
                BlockPos p = remaining.next();
                changes.include(p);
                if (world.isBlockLoaded(p,false) && (!airOnly || world.isAirBlock(p)) && mask.accepts(world.getBlockState(p),sample))
                    plan.previewBlock(p,material);
                if (System.nanoTime()-start >= budget/2) break;
            }
            building = !scene.advance(start+budget) || remaining.hasNext();
        }
        if (scene != null) scene.draw(camera);
    }
}
