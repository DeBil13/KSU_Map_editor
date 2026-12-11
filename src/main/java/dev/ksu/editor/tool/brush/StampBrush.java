package dev.ksu.editor.tool.brush;

import dev.ksu.editor.structure.Orientation;
import dev.ksu.editor.structure.StructureData;
import dev.ksu.editor.tool.PathTool;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import static dev.ksu.editor.tool.brush.BrushOptions.*;
import dev.ksu.editor.tool.ToolParameters;

/** Sites are chosen on a stable grid. Each entry independently controls frequency and placement. */
final class StampBrush {
    private final BrushPlanner b;

    StampBrush(BrushPlanner b) { this.b = b; }

    java.util.function.BooleanSupplier sites() {
        if (b.assets.stamps.isEmpty()) return () -> false;
        BlockPos center = b.request.a;
        if (b.mode.equals("stamp")) {
            b.elements(0,0,i -> site(center,0));
            return () -> false;
        }
        int spacing = b.settings.get(SPACING);
        boolean entire = b.settings.get(SELECTION_SCOPE);
        if (entire && b.clip == null) throw new IllegalArgumentException("selection required");
        long x0 = entire ? b.clip.min.getX() : (long)center.getX()-b.footprint.radius;
        long x1 = entire ? b.clip.max.getX() : (long)center.getX()+b.footprint.radius;
        long z0 = entire ? b.clip.min.getZ() : (long)center.getZ()-b.footprint.radius;
        long z1 = entire ? b.clip.max.getZ() : (long)center.getZ()+b.footprint.radius;
        if (b.clip != null) {
            x0 = Math.max(x0,b.clip.min.getX()); x1 = Math.min(x1,b.clip.max.getX());
            z0 = Math.max(z0,b.clip.min.getZ()); z1 = Math.min(z1,b.clip.max.getZ());
        }
        long gridX = entire ? x0 : center.getX(), gridZ = entire ? z0 : center.getZ();
        long firstX = x0+Math.floorMod(gridX-x0,spacing), firstZ = z0+Math.floorMod(gridZ-z0,spacing);
        final long endX = x1, endZ = z1;
        return new java.util.function.BooleanSupplier() {
            long x = firstX, z = firstZ;
            public boolean getAsBoolean() {
                if (x > endX || z > endZ) return false;
                BlockPos p = BrushFootprint.position(x,center.getY(),z);
                double d = entire ? 0 : b.footprint.distance(x-center.getX(),z-center.getZ());
                z += spacing;
                if (z > endZ) { z = firstZ; x += spacing; }
                b.read(p);
                if (entire || d <= b.footprint.boundary) site(p,d);
                return true;
            }
        };
    }

    private void site(BlockPos p, double distance) {
        if (!b.hit(p,distance)) return;
        BrushAssets.Stamp entry = b.assets.stamp(BrushNoise.unit(b.dab.seed,p.toLong(),3));
        if (entry != null) place(p,entry);
    }

    private void place(BlockPos p, BrushAssets.Stamp s) {
        long key = p.toLong(), seed = b.dab.seed;
        BlockPos near = BrushFootprint.position((long)p.getX()+BrushNoise.jitter(seed,key,4,s.spreadXZ),p.getY(),
                (long)p.getZ()+BrushNoise.jitter(seed,key,5,s.spreadXZ));
        int floor = b.surface.height(near);
        if ((s.surface || b.request.mask != dev.ksu.editor.tool.Mask.OFF) && floor < 0) return;
        long y = (s.surface ? floor+1L : s.height) + BrushNoise.jitter(seed,key,6,s.spreadY);
        if (y < 0 || y > 255) return;
        BlockPos base = new BlockPos(near.getX(),y,near.getZ());
        BlockPos ground = new BlockPos(near.getX(),floor < 0 ? (int)y : floor,near.getZ());
        // Evaluate the supporting surface once per reflected placement, after horizontal jitter.
        int allowed = 0;
        for (int bits=0; bits<=b.axes; bits++) {
            if ((bits & ~b.axes) != 0) continue;
            BlockPos support = b.reflect(ground,bits);
            if (b.filter(support,support)) allowed |= 1 << bits;
        }
        if (allowed == 0) return;
        final int sites = allowed;
        int turn = s.turn ? (int)(BrushNoise.unit(seed,key,7)*4) : 0;
        if (s.item != null) {
            b.copies(base,(dest,bits) -> {
                b.read(dest);
                if (b.settings.get(ToolParameters.FILL_ONLY) && !b.world.isAirBlock(dest)) return;
                if ((sites & (1 << bits)) == 0) return;
                b.plan.drops.add(new BrushPlan.Drop(dest,s,turn*90));
                b.plan.checkSize(b.limits);
            });
            return;
        }
        StructureData data = s.structure;
        Orientation rotation = Orientation.IDENTITY.rotate(1,turn);
        int[] size = rotation.dimensions(data.width,data.height,data.length);
        BlockPos corner = base.add(-(size[0]-1)/2,0,-(size[2]-1)/2);
        b.elements(0,data.size()-1L,index -> {
            int i = (int)index;
            b.sample();
            if (data.skipped(i) || data.code(i) == 0 && !b.settings.get(ToolParameters.INCLUDE_AIR)) return;
            BlockPos local = data.offset(i);
            BlockPos dest = corner.add(turn == 0 ? local : rotation.offset(local,data.width,data.height,data.length));
            if (dest.getY() < 0 || dest.getY() > 255) return;
            IBlockState state = StructureData.decode(data.code(i));
            final net.minecraft.nbt.NBTTagCompound tile;
            try { state = rotation.state(state); tile = dev.ksu.editor.structure.MicroTiles.transform(data.tile(i),rotation); }
            catch (RuntimeException unsupported) { return; }
            final IBlockState rotated = state;

            b.copies(dest,(cell,bits) -> {
                if ((sites & (1 << bits)) != 0) b.placeCell(cell,bits,rotated,tile,true);
            });
        });
    }
}
