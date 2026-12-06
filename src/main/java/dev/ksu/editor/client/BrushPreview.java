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
    private static final long MOVING_WORK = 16_384;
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
    private final PreviewWorldChanges changes = new PreviewWorldChanges();
    private boolean moving;
    private Object resourceModel;
    private BrushPlan plan;
    private String hint;
    private final PaintShell shell = new PaintShell();
    private boolean usingShell;

    void close() {
        shell.clear();
        usingShell = false;
        changes.attach(null);
        plan = null;
        anchor = null;
    }

    void draw(EditorScreen screen, BlockPreview blocks, BlockPos target, Vec3d camera) {
        if (target == null || screen.worldOverlay.hover == null) {
            close();
            blocks.releaseBrush();
            return;
        }
        EditorModel m = screen.model;
        ToolSettings s = m.settings();
        BrushWorkspace b = m.brush;
        EnumFacing side = screen.worldOverlay.hover.sideHit;
        World world = Minecraft.getMinecraft().world;
        changes.attach(world);
        boolean newTarget = !target.equals(anchor) || face != side;
        boolean immediate = s.get(RADIUS) <= BrushRegion.MAX_SHELL_RADIUS;
        boolean coarse = newTarget && s.get(RADIUS)>10;
        // Entity movement and biome packets need not produce block update notifications.
        long now = world.getTotalWorldTime() / 5;
        boolean poll = tick != now && !usingShell && (plan == null || mode(s,"entities") || mode(s,"biome"));
        Object resources = Minecraft.getMinecraft().getBlockRendererDispatcher().getBlockModelShapes().getModelManager().getMissingModel();
        boolean changed = s != currentSettings || newTarget || selection != m.selection || mask != m.mask || samples != m.maskBlocks
                || assets != b.assets || material != m.material || biome != b.biome || seed != b.seed || !Objects.equals(pivot,b.pivot)
                || revision != s.revision() || poll || changes.dirty || resources != resourceModel;
        boolean refine = !changed && moving && !coarse;
        if (changed || refine) {
            changes.reset(target);
            currentSettings = s;
            resourceModel = resources;
            anchor = target; face = side; selection = m.selection; mask = m.mask; samples = m.maskBlocks;
            assets = b.assets; material = m.material; biome = b.biome; seed = b.seed; pivot = b.pivot;
            revision = s.revision(); tick = now;
            hint = null;
            plan = null;
            usingShell = immediate && s.missing() == null && shell.build(m,s,new BrushRegion(s,target,side),changes);
            moving = coarse && !usingShell;
            if (!usingShell) shell.clear();
            if (s.missing() == null && !usingShell) {
                try {
                    plan = BrushPlanner.plan(world,selection,b.request(m,target,side,false),m.limits,assets,coarse ? MOVING_WORK : BrushPlanner.PREVIEW_WORK,coarse,p -> {
                        changes.include(p);
                        if (!world.isBlockLoaded(p,false)) throw new BlockPreview.Full();
                    });
                    if (plan.partial) hint = "ksu.brush.preview.partial";
                } catch (BlockPreview.Full unloaded) {
                    hint = "ksu.brush.preview.unloaded";
                } catch (BrushPlanner.Restricted | IllegalArgumentException unavailable) {
                    hint = "ksu.brush.preview.restricted";
                }
            }
        }
        screen.brushPreviewHint = hint;
        if (usingShell) {
            blocks.releaseBrush();
            shell.draw(camera);
        } else if (plan != null) blocks.draw(plan,target,camera,refine,immediate && plan.blocks.size() <= BrushRenderLayout.PARALLEL_THRESHOLD);
        else blocks.releaseBrush();
        if (mode(s,"scatter") && s.get(SELECTION_SCOPE) && selection != null) {
            WorldOverlay.outline(selection,camera,.95f,.73f,.36f);
            return;
        }
        BrushRegion region = new BrushRegion(s,target,side);
        ShapeOutline.draw(region.outline(), region.coneDirection, camera,.95f,.73f,.36f);
    }
}
