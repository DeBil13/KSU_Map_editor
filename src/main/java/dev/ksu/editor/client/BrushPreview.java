package dev.ksu.editor.client;

import dev.ksu.editor.tool.Box;
import dev.ksu.editor.tool.Mask;
import dev.ksu.editor.tool.ToolSettings;
import dev.ksu.editor.tool.brush.BrushAssets;
import dev.ksu.editor.tool.brush.BrushPlan;
import dev.ksu.editor.tool.brush.BrushPlanner;
import dev.ksu.editor.tool.shape.BrushShape;
import dev.ksu.editor.tool.shape.ShapeVolume;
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
    private BlockPos anchor, pivot;
    private EnumFacing face;
    private Box selection;
    private Mask mask;
    private Set<Integer> samples;
    private BrushAssets assets;
    private IBlockState material;
    private int biome;
    private long seed, revision = -1, tick, budget;
    private BrushPlan plan;

    void draw(EditorScreen screen, BlockPreview blocks, BlockPos target, Vec3d camera) {
        if (target == null || screen.worldOverlay.hover == null) return;
        EditorModel m = screen.model;
        ToolSettings s = m.settings();
        BrushWorkspace b = m.brush;
        EnumFacing side = screen.worldOverlay.hover.sideHit;
        World world = Minecraft.getMinecraft().world;
        long now = world.getTotalWorldTime() / 5, detail = BlockPreview.budget();
        if (!target.equals(anchor) || side != face || selection != m.selection || mask != m.mask || samples != m.maskBlocks
                || assets != b.assets || material != m.material || biome != b.biome || seed != b.seed || !Objects.equals(pivot,b.pivot)
                || revision != s.revision() || tick != now || budget != detail) {
            anchor = target; face = side; selection = m.selection; mask = m.mask; samples = m.maskBlocks;
            assets = b.assets; material = m.material; biome = b.biome; seed = b.seed; pivot = b.pivot;
            revision = s.revision(); tick = now; budget = detail;
            plan = null;
            if (s.missing() == null) {
                try {
                    plan = BrushPlanner.plan(world,selection,b.request(m,target,side,false),m.limits,assets,detail * 8,p -> {
                        if (!world.isBlockLoaded(p,false)) throw new BlockPreview.Full();
                    });
                } catch (BlockPreview.Full | BrushPlanner.Restricted | IllegalArgumentException unavailable) {
                    // Keep the footprint when an operation exceeds available detail or server limits.
                }
            }
        }
        if (plan != null) blocks.draw(plan,target,camera);
        if (mode(s,"scatter") && s.get(SELECTION_SCOPE) && selection != null) {
            WorldOverlay.outline(selection,camera,.95f,.73f,.36f);
            return;
        }
        // Show the contact plane even for zero strength and filtered-out strokes.
        int axis = (mode(s,"paint") || mode(s,"extrude") || mode(s,"inset")) ? side.getAxis().ordinal() : 1;
        long r = s.get(RADIUS);
        long x = axis == 0 ? 0 : r, y = axis == 1 ? 0 : r, z = axis == 2 ? 0 : r;
        String form = s.get(FORM);
        BrushShape shape = form.equals("square") || form.equals("cube") ? BrushShape.CUBE : BrushShape.CYLINDER;
        ShapeOutline.draw(new ShapeVolume(shape,axis,target.getX()-x,target.getY()-y,target.getZ()-z,
                target.getX()+x,target.getY()+y,target.getZ()+z), camera,.95f,.73f,.36f);
    }
}
