package dev.ksu.editor.tool.brush;

import dev.ksu.editor.network.EditRequest;
import dev.ksu.editor.structure.Orientation;
import dev.ksu.editor.tool.*;
import java.util.function.Consumer;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.*;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;
import static dev.ksu.editor.tool.ToolParameters.*;
import static dev.ksu.editor.tool.brush.BrushOptions.*;
import net.minecraft.tileentity.TileEntity;
import dev.ksu.editor.structure.StructureData;
import java.util.Set;
import java.util.HashSet;

public final class BrushPlanner {
    final World world;
    final Box clip;
    final EditRequest request;
    final Limits limits;
    final BrushAssets assets;
    final BrushPlan plan = new BrushPlan();
    final ToolSettings settings;
    final BrushDab dab;
    final BrushSurface surface;
    final BrushRegion region;
    final BrushFootprint footprint;
    final String mode;
    private final Consumer<BlockPos> checked;
    private final long workLimit;
    private final long mirrorX, mirrorY, mirrorZ;
    final int axes;
    private long work;
    private final IBlockState paintMaterial;
    private final boolean preview, maskedTerrain;
    final Box previewWindow;
    private static final int PREVIEW_CELLS = 8192;
    public static final long PREVIEW_WORK = 262144;

    private static final class DetailLimit extends RuntimeException {
        DetailLimit() { super(null,null,false,false); }
    }

    private BrushPlanner(World world, Box clip, EditRequest r, Limits limits, BrushAssets assets, long workLimit, boolean preview, boolean moving, Consumer<BlockPos> checked) {
        this.world = world;
        this.clip = clip;
        this.request = r;
        this.assets = assets;
        this.preview = preview;
        paintMaterial = assets.materials.isEmpty() ? StructureData.material(r.material) : null;
        this.limits = limits;
        this.checked = checked;
        this.workLimit = workLimit;
        settings = r.settings;
        dab = r.dab;
        mode = settings.get(operation(settings.tool));
        region = new BrushRegion(settings,r.a,dab.face);
        footprint = region.footprint;
        maskedTerrain = sculpts(settings) && r.mask != Mask.OFF;
        surface = new BrushSurface(world, limits, this::read,state -> !maskedTerrain || r.mask.accepts(state,r.maskBlocks));
        String mirror = settings.get(MIRROR);
        axes = (mirror.contains("x") ? 1 : 0) | (mirror.contains("y") ? 2 : 0) | (mirror.contains("z") ? 4 : 0);
        previewWindow = preview ? detailWindow(moving) : null;
        plan.partial = previewWindow != null;
        BlockPos pivot = dab.pivot == null ? r.a : dab.pivot;
        if (dab.pivot == null && clip != null) {
            mirrorX = (long)clip.min.getX() + clip.max.getX();
            mirrorY = (long)clip.min.getY() + clip.max.getY();
            mirrorZ = (long)clip.min.getZ() + clip.max.getZ();
        } else {
            mirrorX = 2L*pivot.getX(); mirrorY = 2L*pivot.getY(); mirrorZ = 2L*pivot.getZ();
        }
    }

    // Limit source iteration, keeping the real shape, selection and mirror pivot for planning.
    private Box detailWindow(boolean moving) {
        if (mode.equals("stamp") || mode.equals("entities")) return null;
        int span = moving ? 3 : footprint.flat ? 32 : 10;
        boolean entireSelection = mode.equals("scatter") && settings.get(SELECTION_SCOPE) && clip != null;
        if (footprint.radius <= span && !entireSelection) return null;
        BlockPos center = region.center;
        boolean mirroredPaint = axes != 0 && (settings.tool == Tool.SCULPT || mode.equals("paint") || mode.equals("erase") || mode.equals("tree"));
        if (clip == null || mirroredPaint) return new Box(center.add(-span,-span,-span),center.add(span,span,span));

        int x = Math.max(clip.min.getX(),Math.min(center.getX(),clip.max.getX()));
        int y = Math.max(clip.min.getY(),Math.min(center.getY(),clip.max.getY()));
        int z = Math.max(clip.min.getZ(),Math.min(center.getZ(),clip.max.getZ()));
        BlockPos low = new BlockPos(Math.max(clip.min.getX(),x-span),Math.max(clip.min.getY(),y-span),Math.max(clip.min.getZ(),z-span));
        BlockPos high = new BlockPos(Math.min(clip.max.getX(),x+span),Math.min(clip.max.getY(),y+span),Math.min(clip.max.getZ(),z+span));
        if (low.equals(clip.min) && high.equals(clip.max)) return null;
        return new Box(low,high);
    }

    public static BrushPlan plan(World world, Box clip, EditRequest r, Limits limits, BrushAssets assets, Consumer<BlockPos> check) {
        return plan(world,clip,r,limits,assets,0,check);
    }

    public static BrushPlan plan(World world, Box clip, EditRequest r, Limits limits, BrushAssets assets,
                                 long previewWork, Consumer<BlockPos> check) {
        return plan(world,clip,r,limits,assets,previewWork,false,check);
    }

    public static BrushPlan plan(World world, Box clip, EditRequest r, Limits limits, BrushAssets assets,
                                 long previewWork, boolean moving, Consumer<BlockPos> check) {
        long max = limits.get(Limits.BRUSH_WORK);
        if (previewWork > 0 && (max == 0 || previewWork < max)) max = previewWork;
        BrushPlanner brush = new BrushPlanner(world, clip, r, limits, assets,max,previewWork > 0,moving,check);
        try { brush.generate(); }
        catch (DetailLimit exhausted) { brush.plan.partial = true; }
        return brush.plan;
    }

    void sample() {
        if (workLimit > 0 && ++work > workLimit) {
            if (preview && !limits.exceeds(Limits.BRUSH_WORK,work)) throw new DetailLimit();
            throw new PathTool.Rejected(PathTool.Problem.LIMIT);
        }
        if (preview && plan.blocks.size() + plan.biomes.size() + plan.drops.size() + plan.removed.size() >= PREVIEW_CELLS)
            throw new DetailLimit();
    }

    void read(BlockPos pos) {
        sample();
        checked.accept(pos);
    }

    private void generate() {
        if (settings.get(STRENGTH) == 0) return;
        if (settings.tool != Tool.SCULPT && settings.get(MIN_SLOPE) > settings.get(MAX_SLOPE)) throw new IllegalArgumentException("slope range");
        if (mode.equals("paint") && assets.paintsNothing()) return;
        if (!preview && (settings.tool == Tool.SCULPT || mode.equals("paint") || mode.equals("erase") || mode.equals("tree"))) {
            double cells = region.candidateCells(axes == 0 ? clip : null);
            if (cells == 0) return;
            Runtime vm = Runtime.getRuntime();
            long available = vm.maxMemory() - (vm.totalMemory() - vm.freeMemory());
            // Allow room for the world, block snapshots, rollback data and other editors.
            // Budget the whole gesture before allocating its first per-cell object.
            double copies = 1 << Integer.bitCount(axes);
            if (cells * copies * 512 > available / 3) throw new InsufficientMemory();
        }
        if (settings.tool == Tool.SCULPT) { new SculptBrush(this).run(); return; }
        if (mode.equals("entities")) { entities(); return; }
        if (mode.equals("paint") || mode.equals("erase") || mode.equals("tree")) { new PaintBrush(this).run(); return; }
        if (stamps(settings)) { new StampBrush(this).run(); return; }
        if (mode.equals("biome") && (dab.biome >= 255 || Biome.getBiome(dab.biome) == null))
            throw new IllegalArgumentException("biome id");
        boolean facing = mode.equals("extrude") || mode.equals("inset");
        TerrainBrush terrain = new TerrainBrush(this);
        footprint.visit(request.a, facing ? dab.face : EnumFacing.UP, previewWindow == null ? clip : previewWindow, (point, distance) -> {
            read(point);
            if (!hit(point, distance)) return;
            if (facing) terrain.face(point, distance);
            else {
                int h = terrain.height(point, distance);
                if (h < 0) return;
                BlockPos ground = new BlockPos(point.getX(), h, point.getZ());
                if (mode.equals("biome")) biome(ground);
                else terrain.column(ground, distance);
            }
        });
    }

    void visitVolume(Consumer<BlockPos> visit) {
        if (region.center.getY()<0 || region.center.getY()>255) return;
        EnumFacing normal = EnumFacing.getFacingFromAxis(EnumFacing.AxisDirection.POSITIVE,dab.face.getAxis());
        // A source outside the selection may reflect to a destination inside it.
        Box bounds = previewWindow != null ? previewWindow : axes == 0 ? clip : null;
        footprint.visit(region.center,normal,bounds,(point,distance) -> visitColumn(point,distance,normal,bounds,visit));
    }

    private void visitColumn(BlockPos point,double distance,EnumFacing axis,Box clip,Consumer<BlockPos> visit) {
        sample();
        int normal = region.axis;
        long center = BrushFootprint.coordinate(point,normal);
        long low = region.low(distance), high = region.high(distance);
        if (normal == 1) {
            low = Math.max(low,-center);
            high = Math.min(high,255-center);
        }
        if (clip != null) {
            low = Math.max(low,BrushFootprint.coordinate(clip.min,normal)-center);
            high = Math.min(high,BrushFootprint.coordinate(clip.max,normal)-center);
        }
        for (long offset = low; offset <= high; offset++) {
            sample();
            BlockPos dest = BrushFootprint.position(point.getX()+offset*axis.getXOffset(),
                    point.getY()+offset*axis.getYOffset(),point.getZ()+offset*axis.getZOffset());
            double edge = distance;
            if (footprint.form.equals("sphere")) edge = Math.hypot(distance,offset);
            else if (footprint.form.equals("cube")) edge = Math.max(distance,Math.abs(offset));
            if (!hit(dest,edge)) continue;
            visit.accept(dest);
        }
    }

    boolean hit(BlockPos pos, double distance) {
        return BrushNoise.chance(dab.seed, pos.toLong(), 1, footprint.coverage(distance, settings.get(STRENGTH), settings.get(FEATHER)));
    }

    IBlockState material(BlockPos pos) {
        return assets.paint(paintMaterial, BrushNoise.unit(dab.seed,pos.toLong(),2));
    }

    BlockPos reflect(BlockPos pos, int bits) {
        long y = (bits & 2) != 0 ? mirrorY-pos.getY() : pos.getY();
        if (y < 0 || y > 255) return null;
        return BrushFootprint.position((bits & 1) != 0 ? mirrorX-pos.getX() : pos.getX(), y,
                (bits & 4) != 0 ? mirrorZ-pos.getZ() : pos.getZ());
    }

    interface Reflection { void visit(BlockPos pos, int bits); }
    void copies(BlockPos pos, Reflection visitor) {
        for (int bits = 0; bits <= axes; bits++) {
            if ((bits & ~axes) != 0) continue;
            BlockPos dest = reflect(pos,bits);
            if (dest == null || clip != null && !clip.contains(dest)) continue;
            // Points on the symmetry plane belong to the original side.
            if (((bits & 1) != 0 && dest.getX() == pos.getX()) || ((bits & 2) != 0 && dest.getY() == pos.getY())
                    || ((bits & 4) != 0 && dest.getZ() == pos.getZ())) continue;
            visitor.visit(dest, bits);
        }
    }

    boolean filter(BlockPos sample, BlockPos floor) {
        if (sample == null || floor == null) return false;
        IBlockState before = surface.state(sample);
        if (!request.mask.accepts(before, request.maskBlocks)) return false;
        if (settings.get(MIN_SLOPE) == 0 && settings.get(MAX_SLOPE) == 90) return true;
        double angle = surface.slope(floor);
        return angle >= settings.get(MIN_SLOPE) && angle <= settings.get(MAX_SLOPE);
    }

    void block(BlockPos pos, IBlockState state, NBTTagCompound tile, boolean exact, BlockPos sample, BlockPos floor) {
        if (state == null || pos.getY() < 0 || pos.getY() > 255) return;
        copies(pos,(dest,bits) -> {
            if (!filter(reflect(sample,bits),reflect(floor,bits))) return;
            placeCell(dest,bits,state,tile,exact);
        });
    }

    void paintOnSurface(BlockPos pos, BlockPos skin) {
        IBlockState material = material(pos);
        if (material == null) return;
        copies(pos,(dest,bits) -> {
            BlockPos support = reflect(skin,bits);
            if (!filter(support,support) || world.isAirBlock(support)) return;
            read(dest);
            if (!world.isAirBlock(dest) || !material.getBlock().canPlaceBlockAt(world,dest)) return;
            placeCell(dest,bits,material,null,false);
        });
    }

    void placeCell(BlockPos dest,int bits,IBlockState state,NBTTagCompound tile,boolean exact) {
        IBlockState before = surface.state(dest);
        if (maskedTerrain && before.getBlock()!=Blocks.AIR
                && !request.mask.accepts(before,request.maskBlocks)) return;
        if (!mode.equals("erase") && !mode.equals("carve") && settings.get(FILL_ONLY) && !world.isAirBlock(dest)) return;
        IBlockState oriented = state;
        if (bits != 0) {
            Orientation orientation = Orientation.IDENTITY;
            for (int i = 0; i < 3; i++) if ((bits & (1 << i)) != 0) orientation = orientation.mirror(i);
            try { oriented = orientation.state(state); tile = dev.ksu.editor.structure.MicroTiles.transform(tile,orientation); }
            catch (RuntimeException unsupported) { return; }
        }
        // Vanilla checks bushes on a later world tick. Do not queue unsupported plants in a volumetric dab.
        if (mode.equals("paint") && oriented.getBlock() instanceof net.minecraft.block.BlockBush
                && !((net.minecraft.block.BlockBush) oriented.getBlock()).canBlockStay(world,dest,oriented)) return;
        if (!limits.blocks.editable(before) || !limits.blocks.editable(oriented)) throw new Restricted();
        // A later overlapping stamp can restore a cell to its original state.
        if (oriented == before && (!exact || sameTile(dest,tile))) plan.blocks.remove(dest);
        else plan.blocks.put(dest,new BrushPlan.Cell(oriented,tile,exact));
        plan.checkSize(limits);
    }

    private boolean sameTile(BlockPos pos, NBTTagCompound expected) {
        TileEntity current = world.getTileEntity(pos);
        if (expected == null || current == null) return current == null && expected == null;
        try { return current.writeToNBT(new NBTTagCompound()).equals(StructureData.at(expected,pos)); }
        catch (RuntimeException unreadable) { return true; } // Keep this cell, including its current tile.
    }

    private final Set<Long> biomeColumns = new HashSet<>();

    private void biome(BlockPos ground) {
        copies(ground,(dest,bits) -> {
            if (!filter(dest,dest)) return;
            long column = ((long)dest.getX() << 32) ^ (dest.getZ() & 0xffffffffL);
            if (Biome.getIdForBiome(world.getBiome(dest)) != dab.biome && biomeColumns.add(column)) plan.biomes.put(dest,dab.biome);
            plan.checkSize(limits);
        });
    }

    private void entities() {
        for (int bits=0; bits<=axes; bits++) {
            if ((bits & ~axes) != 0) continue;
            BlockPos center = reflect(request.a,bits);
            if (center == null) continue;
            String group = settings.get(ENTITY_GROUP);
            // Iterate tracked entities rather than querying all chunks in a potentially enormous radius.
            for (Entity entity : world.loadedEntityList) {
                sample();
                if (!editableEntity(entity)) continue;
                if (!inGroup(entity,group)) continue;
                BlockPos at = new BlockPos(entity.posX,entity.posY,entity.posZ);
                if (clip != null && !clip.contains(at)) continue;
                if (footprint.distance((long)at.getX()-center.getX(),(long)at.getZ()-center.getZ()) > footprint.radius) continue;
                BlockPos original = reflect(at,bits);
                if (original == null || !region.contains(original) || !hit(original,region.distance(original))
                        || EntityList.getKey(entity) == null) continue;
                int y = surface.height(at);
                BlockPos floor = y < 0 ? at : new BlockPos(at.getX(),y,at.getZ());
                if (filter(floor,floor)) plan.removed.put(entity.getUniqueID(), entity);
                plan.checkSize(limits);
            }
        }
    }

    static boolean inGroup(Entity entity, String group) {
        if (group.equals("all")) return true;
        if (entity instanceof EntityItem) return group.equals("items");
        if (entity instanceof EntityLiving) return group.equals("mobs");
        return group.equals("other");
    }

    public static boolean editableEntity(Entity e) {
        // Riding graphs can contain players or extend beyond the stroke. Edit only independent entities.
        return !(e instanceof EntityPlayer) && !e.isDead && !e.isRiding() && !e.isBeingRidden();
    }
    public static final class InsufficientMemory extends IllegalArgumentException {}
    public static final class Restricted extends RuntimeException {}
}
