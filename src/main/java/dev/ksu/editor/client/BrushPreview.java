package dev.ksu.editor.client;

import dev.ksu.editor.tool.Box;
import dev.ksu.editor.tool.Mask;
import dev.ksu.editor.tool.ToolSettings;
import dev.ksu.editor.tool.brush.BrushAssets;
import dev.ksu.editor.tool.brush.BrushPlan;
import dev.ksu.editor.tool.brush.BrushPlanner;
import dev.ksu.editor.tool.brush.BrushRegion;
import java.util.Objects;
import java.util.Set;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import static dev.ksu.editor.tool.ToolParameters.RADIUS;
import static dev.ksu.editor.tool.brush.BrushOptions.*;

/** Reuse a dab until its inputs or observed world change. Planning never mutates the client world. */
final class BrushPreview {
    private BrushPlanner planner;
    private BrushScene scene;
    private BlockPos anchor, pivot;
    private EnumFacing face;
    private Box selection;
    private Mask mask;
    private Set<Integer> samples;
    private BrushAssets assets;
    private IBlockState material;
    private int biome;
    private ToolSettings currentSettings;
    private long seed, revision = -1, tick;
    private final Set<BlockPos> missingChunks = new java.util.HashSet<>();
    private boolean building;
    private final PreviewWorldChanges changes = new PreviewWorldChanges();
    private World currentWorld;
    private Object resourceModel;
    private String hint;
    private final PaintShell shell = new PaintShell();
    private boolean usingShell;

    void close() {
        shell.clear();
        usingShell = false;
        changes.attach(null);
        clearScene();
        anchor = null;
        currentWorld = null;
        missingChunks.clear();
        building = false;
    }

    private void clearScene() {
        if (scene != null) scene.close();
        scene = null;
        planner = null;
    }

    void draw(EditorScreen screen, BlockPos target, Vec3d camera) {
        if (target == null || screen.worldOverlay.hover == null) {
            close();
            return;
        }
        EditorModel m = screen.model;
        ToolSettings s = m.settings();
        BrushWorkspace b = m.brush;
        EnumFacing side = screen.worldOverlay.hover.sideHit;
        World world = Minecraft.getMinecraft().world;
        changes.attach(world);
        boolean newTarget = !target.equals(anchor) || face != side;
        long now = world.getTotalWorldTime() / 5;
        boolean poll = false;
        if (tick != now && !building) {
            tick = now;
            poll = mode(s,"entities") || missingChunks.stream().anyMatch(p -> world.isBlockLoaded(p,false));
        }
        Object resources = Minecraft.getMinecraft().getBlockRendererDispatcher().getBlockModelShapes().getModelManager().getMissingModel();
        boolean changed = s != currentSettings || newTarget || selection != m.selection || mask != m.mask || samples != m.maskBlocks
                || assets != b.assets || material != m.material || biome != b.biome || seed != b.seed || !Objects.equals(pivot,b.pivot)
                || revision != s.revision() || poll || (changes.dirty && !building) || world != currentWorld || resources != resourceModel;
        long start = System.nanoTime(), budget = PreviewConfig.frameMillis * 1_000_000L;
        try {
            if (changed) {
                if (!newTarget) changes.logRestart(m.tool.id,target,
                        poll ? (mode(s,"entities") ? "entity scan" : "chunk loaded") : "tool inputs or resources");
                changes.reset(target);
                clearScene();
                currentWorld = world;
                currentSettings = s;
                resourceModel = resources;
                anchor = target; face = side; selection = m.selection; mask = m.mask; samples = m.maskBlocks;
                assets = b.assets; material = m.material; biome = b.biome; seed = b.seed; pivot = b.pivot;
                revision = s.revision(); tick = now;
                hint = null;
                building = false;
                missingChunks.clear();
                usingShell = false;
                if (PreviewConfig.lowMemory()) throw new BrushPlanner.InsufficientMemory();
                usingShell = s.missing() == null && PreviewConfig.shellRadius > 0 && s.get(RADIUS)<=PreviewConfig.shellRadius
                        && shell.build(m,s,new BrushRegion(s,target,side),changes);
                if (!usingShell) {
                    shell.clear();
                    if (s.missing() == null) {
                        planner = BrushPlanner.preview(world,selection,b.request(m,target,side,false),m.limits,assets,
                                material != null && material.getBlock().getRenderLayer()==net.minecraft.util.BlockRenderLayer.SOLID,p -> {
                            changes.include(p);
                            if (!world.isBlockLoaded(p,false)) {
                                missingChunks.add(new BlockPos(p.getX() & ~15,0,p.getZ() & ~15));
                                throw BrushPlanner.MissingChunk.INSTANCE;
                            }
                        });
                        scene = new BrushScene(planner.result());
                    }
                }
            }
            if (building && PreviewConfig.lowMemory()) throw new BrushPlanner.InsufficientMemory();
            if (planner != null) {
                do {
                    try {
                        if (!planner.step()) { planner = null; break; }
                    } catch (BrushPlanner.MissingChunk unavailable) { /* Keep processing the loaded part of the stroke. */ }
                } while (System.nanoTime() - start < budget/2);
            }
            if (scene != null) {
                boolean baked = scene.advance(start+budget);
                boolean wasBuilding = building;
                building = !baked || planner != null;
                if (wasBuilding && !building) tick = now;
                hint = building ? "ksu.brush.preview.building" : missingChunks.isEmpty() ? null : "ksu.brush.preview.unloaded";
                scene.draw(camera);
            }
            if (usingShell) shell.draw(camera);
        } catch (BrushPlanner.InsufficientMemory memory) {
            clearScene();
            shell.clear();
            usingShell = false;
            building = false;
            hint = "ksu.brush.preview.memory";
        } catch (dev.ksu.editor.tool.PathTool.Rejected rejected) {
            clearScene();
            building = false;
            hint = rejected.reason == dev.ksu.editor.tool.PathTool.Problem.LIMIT ? "ksu.result.limit" : "ksu.result.range";
        } catch (BrushPlanner.Restricted | IllegalArgumentException unavailable) {
            clearScene();
            building = false;
            hint = "ksu.brush.preview.restricted";
        }
        screen.brushPreviewHint = hint;
        if (mode(s,"scatter") && s.get(SELECTION_SCOPE) && selection != null) {
            WorldOverlay.outline(selection,camera,.95f,.73f,.36f);
            return;
        }
        BrushRegion region = new BrushRegion(s,target,side);
        ShapeOutline.draw(region.outline(), region.coneDirection, camera,.95f,.73f,.36f);
    }
}
