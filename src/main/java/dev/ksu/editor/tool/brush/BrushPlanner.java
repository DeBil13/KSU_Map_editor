package dev.ksu.editor.tool.brush;

import dev.ksu.editor.network.EditRequest;
import dev.ksu.editor.structure.Orientation;
import dev.ksu.editor.tool.*;
import java.util.function.Consumer;
import java.util.function.BooleanSupplier;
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
    private long levelCellBudget = Long.MAX_VALUE;
    private final IBlockState paintMaterial;
    private final boolean preview, maskedTerrain, fillOnly;
    private BooleanSupplier next;
    private Runnable finish;
    private java.util.function.LongConsumer element;
    private long index, last;

    // Finish this site's elements before moving the outer cursor (stamp overlaps depend on order).
    void elements(long from,long to,java.util.function.LongConsumer work) {
        index = from;
        last = to;
        element = work;
    }

    private BrushPlanner(World world, Box clip, EditRequest r, Limits limits, BrushAssets assets, boolean preview, Consumer<BlockPos> checked) {
        this.world = world;
        this.clip = clip;
        this.request = r;
        this.assets = assets;
        this.preview = preview;
        paintMaterial = assets.materials.isEmpty() ? StructureData.material(r.material) : null;
        this.limits = limits;
        this.checked = checked;
        this.workLimit = limits.get(Limits.BRUSH_WORK);
        settings = r.settings;
        dab = r.dab;
        mode = settings.get(operation(settings.tool));
        region = new BrushRegion(settings,r.a,dab.face);
        footprint = region.footprint;
        fillOnly = settings.tool.parameters.contains(FILL_ONLY) && !mode.equals("erase") && !mode.equals("carve") && settings.get(FILL_ONLY);
        maskedTerrain = sculpts(settings) && r.mask != Mask.OFF;
        surface = new BrushSurface(world, limits, this::read,state -> !maskedTerrain || r.mask.accepts(state,r.maskBlocks));
        String mirror = settings.get(MIRROR);
        axes = (mirror.contains("x") ? 1 : 0) | (mirror.contains("y") ? 2 : 0) | (mirror.contains("z") ? 4 : 0);
        BlockPos pivot = dab.pivot == null ? r.a : dab.pivot;
        if (dab.pivot == null && clip != null) {
            mirrorX = (long)clip.min.getX() + clip.max.getX();
            mirrorY = (long)clip.min.getY() + clip.max.getY();
            mirrorZ = (long)clip.min.getZ() + clip.max.getZ();
        } else {
            mirrorX = 2L*pivot.getX(); mirrorY = 2L*pivot.getY(); mirrorZ = 2L*pivot.getZ();
        }
    }

    /** The client has no snapshot for this sample yet. Only the current unit of work is skipped. */
    public static final class MissingChunk extends RuntimeException {
        public static final MissingChunk INSTANCE = new MissingChunk();
        private MissingChunk() { super(null,null,false,false); }
    }

    public static BrushPlan plan(World world, Box clip, EditRequest r, Limits limits, BrushAssets assets, Consumer<BlockPos> check) {
        BrushPlanner brush = new BrushPlanner(world,clip,r,limits,assets,false,check);
        brush.generate();
        while (brush.step()) { /* The server completes one atomic plan. */ }
        return brush.plan;
    }

    public static BrushPlanner preview(World world, Box clip, EditRequest r, Limits limits, BrushAssets assets, boolean opaqueModel, Consumer<BlockPos> check) {
        BrushPlanner brush = new BrushPlanner(world,clip,r,limits,assets,true,check);
        if (opaqueModel && uniformPaint(r.settings,clip,r.mask,assets,limits,brush.paintMaterial)) {
            brush.plan.solidRegion = brush.region;
            brush.plan.solidMaterial = brush.paintMaterial;
            brush.next = brush.region.surfaceColumns((pos,side) -> {
                try {
                    if (!brush.plan.blocks.containsKey(pos) && brush.surface.state(pos)!=brush.paintMaterial)
                        brush.plan.block(pos,new BrushPlan.Cell(brush.paintMaterial,null,false));
                } catch (MissingChunk unavailable) { /* The other side of a horizontal run may be loaded. */ }
            });
        } else brush.generate();
        return brush;
    }

    /** Both shell renderers require every cell in the region to end up as the same opaque solid. */
    public static boolean uniformPaint(ToolSettings settings,Box clip,Mask mask,BrushAssets assets,Limits limits,IBlockState material) {
        return mode(settings,"paint") && settings.get(MIRROR).equals("none") && clip==null && mask==Mask.OFF && assets.materials.isEmpty()
                && !settings.get(FILL_ONLY) && !settings.get(PAINT_ON_BLOCKS) && settings.get(STRENGTH)==100
                && settings.get(FEATHER)==0 && settings.get(MIN_SLOPE)==0 && settings.get(MAX_SLOPE)==90
                && limits.blocks.unrestricted() && limits.get(Limits.BLOCKS)==0 && limits.get(Limits.BRUSH_WORK)==0
                && material!=null && material.isFullCube() && material.isOpaqueCube() && !material.getBlock().hasTileEntity(material);
    }

    public BrushPlan result() { return plan; }

    /** Advance the same traversal in server order without restarting or clipping its footprint. */
    public boolean step() {
        if (element != null && index <= last) {
            element.accept(index++);
            return true;
        }
        element = null;
        if (next != null && next.getAsBoolean()) return true;
        next = null;
        if (element != null) return true;
        if (finish != null) { Runnable complete = finish; finish = null; complete.run(); }
        return false;
    }

    void onFinish(Runnable action) { finish = action; }

    void sample() {
        if (workLimit > 0 && ++work > workLimit) throw new PathTool.Rejected(PathTool.Problem.LIMIT);
    }

    void read(BlockPos pos) {
        sample();
        checked.accept(pos);
    }

    private void generate() {
        if (settings.get(STRENGTH) == 0) return;
        if (settings.tool != Tool.SCULPT && settings.get(MIN_SLOPE) > settings.get(MAX_SLOPE)) throw new IllegalArgumentException("slope range");
        if (usesPalette(settings) && assets.paintsNothing()) return;
        if (!preview && instantLevel(settings)) {
            // The height of each column is known only after sampling the terrain.
            Runtime vm = Runtime.getRuntime();
            levelCellBudget = (vm.maxMemory() - (vm.totalMemory() - vm.freeMemory())) / (3L * 512);
        }
        if (!preview && (settings.tool == Tool.SCULPT || usesPalette(settings) || mode.equals("erase") || mode.equals("tree"))) {
            double cells = region.candidateCells(axes == 0 ? clip : null);
            if (cells == 0) return;
            Runtime vm = Runtime.getRuntime();
            long available = vm.maxMemory() - (vm.totalMemory() - vm.freeMemory());
            // Allow room for the world, block snapshots, rollback data and other editors.
            // Budget the whole gesture before allocating its first per-cell object.
            double copies = 1 << Integer.bitCount(axes);
            if (cells * copies * 512 > available / 3) throw new InsufficientMemory();
        }
        if (settings.tool == Tool.COAT) { new CoatingBrush(this).run(); return; }
        if (settings.tool == Tool.SCULPT) { new SculptBrush(this).run(); return; }
        if (mode.equals("entities")) { elements(0,0,i -> entities()); return; }
        if (mode.equals("paint") || mode.equals("erase") || mode.equals("tree")) { new PaintBrush(this).run(); return; }
        if (stamps(settings)) { next = new StampBrush(this).sites(); return; }
        if (mode.equals("biome") && (!dev.ksu.editor.tool.BiomeColumns.supports(dab.biome) || Biome.getBiome(dab.biome) == null))
            throw new IllegalArgumentException("biome id");
        boolean facing = alongFace(settings);
        TerrainBrush terrain = new TerrainBrush(this);
        next = footprint.columns(request.a, facing ? dab.face : EnumFacing.UP, clip, (point, distance) -> {
            read(point);
            if (!hit(point, distance)) return;
            if (mode.equals("biome")) {
                // A biome belongs to the X/Z column, including empty space and covered ground.
                int y = point.getY();
                if (clip != null && !clip.contains(point)) y = clip.centerCell().getY();
                biome(new BlockPos(point.getX(),y,point.getZ()));
            } else if (facing) terrain.face(point, distance);
            else {
                int h = terrain.height(point, distance);
                if (h < 0) return;
                BlockPos ground = new BlockPos(point.getX(), h, point.getZ());
                terrain.column(ground, distance);
            }
        });
    }

    void visitVolume(Consumer<BlockPos> visit) {
        if (region.center.getY()<0 || region.center.getY()>255) return;
        EnumFacing normal = EnumFacing.getFacingFromAxis(EnumFacing.AxisDirection.POSITIVE,dab.face.getAxis());
        // A source outside the selection may reflect to a destination inside it.
        Box bounds = axes == 0 ? clip : null;
        next = footprint.columns(region.center,normal,bounds,(point,distance) -> visitColumn(point,distance,normal,bounds,visit));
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
        elements(low,high,offset -> {
            sample();
            BlockPos dest = BrushFootprint.position(point.getX()+offset*axis.getXOffset(),
                    point.getY()+offset*axis.getYOffset(),point.getZ()+offset*axis.getZOffset());
            double edge = distance;
            if (footprint.form.equals("sphere")) edge = Math.hypot(distance,offset);
            else if (footprint.form.equals("cube")) edge = Math.max(distance,Math.abs(offset));
            if (hit(dest,edge)) visit.accept(dest);
        });
    }

    boolean usesPlants() {
        return paintMaterial != null && paintMaterial.getBlock() instanceof net.minecraft.block.BlockBush
                || assets.materials.stream().anyMatch(m -> m.state.getBlock() instanceof net.minecraft.block.BlockBush);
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
        if (fillOnly && !world.isAirBlock(dest)) return;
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
        if (oriented == before && (!exact || sameTile(dest,tile))) plan.block(dest,null);
        else plan.block(dest,new BrushPlan.Cell(oriented,tile,exact));
        plan.checkSize(limits);
        if (plan.blocks.size() > levelCellBudget) throw new InsufficientMemory();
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
            if (Biome.getIdForBiome(world.getBiome(dest)) != dab.biome && biomeColumns.add(column)) {
                plan.biomes.put(dest,dab.biome);
                plan.changed(dest);
            }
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
                if (footprint.distance((long)at.getX()-center.getX(),(long)at.getZ()-center.getZ()) > footprint.boundary) continue;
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
