package dev.ksu.editor.tool.brush;

import dev.ksu.editor.structure.StructureData;

import dev.ksu.editor.network.EditRequest;
import dev.ksu.editor.tool.*;
import java.util.function.ToIntBiFunction;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.chunk.IChunkProvider;
import org.junit.BeforeClass;
import org.junit.Test;
import static dev.ksu.editor.tool.ToolParameters.*;
import static dev.ksu.editor.tool.brush.BrushOptions.*;
import static org.junit.Assert.*;

public class TerrainBrushTest {
    private static final BlockPos HIT = new BlockPos(0,64,0);
    @BeforeClass public static void bootstrap() { Bootstrap.register(); }

    private World terrain(ToIntBiFunction<Integer,Integer> height) {
        return terrain(height,p -> Blocks.STONE);
    }

    private World terrain(ToIntBiFunction<Integer,Integer> height,java.util.function.Function<BlockPos,Block> solid) {
        return new World(null,null,new WorldProviderSurface(),null,false) {
            @Override protected IChunkProvider createChunkProvider() { return null; }
            @Override protected boolean isChunkLoaded(int x, int z, boolean empty) { return true; }
            @Override public net.minecraft.world.biome.Biome getBiome(BlockPos pos) { return net.minecraft.init.Biomes.PLAINS; }
            @Override public int getHeight() { return 256; }
            @Override public IBlockState getBlockState(BlockPos p) {
                return (p.getY() <= height.applyAsInt(p.getX(),p.getZ()) ? solid.apply(p) : Blocks.AIR).getDefaultState();
            }
            @Override public net.minecraft.tileentity.TileEntity getTileEntity(BlockPos pos) { return null; }
            @Override public boolean isAirBlock(BlockPos p) { return getBlockState(p).getBlock() == Blocks.AIR; }
        };
    }

    @Test public void shellFacesMatchPaintVolumeOnEveryAxisAndWorldHeightBoundary() {
        for (String form : new String[]{"circle","square","sphere","cube","cone","cylinder"}) {
            EditRequest r = dab(form,"paint");
            for (int radius : new int[]{0,3}) for (int y : new int[]{0,64,255}) for (EnumFacing hit : EnumFacing.VALUES) {
                r.settings.set(RADIUS,radius);
                BrushRegion region = new BrushRegion(r.settings,new BlockPos(-17,y,18),hit);
                java.util.Map<BlockPos,Integer> expected = new java.util.HashMap<>();
                java.util.Map<BlockPos,Integer> actual = new java.util.HashMap<>();
                for (BlockPos p : BlockPos.getAllInBox(region.center.add(-radius,-radius,-radius),
                        region.center.add(radius,radius,radius))) {
                    if (p.getY()<0 || p.getY()>255 || !region.contains(p)) continue;
                    int faces = 0;
                    for (EnumFacing side : EnumFacing.VALUES) {
                        BlockPos neighbor = p.offset(side);
                        if (neighbor.getY()<0 || neighbor.getY()>255 || !region.contains(neighbor))
                            faces |= 1 << side.ordinal();
                    }
                    if (faces != 0) expected.put(p,faces);
                }
                region.visitFaces((p,side) -> {
                    int bit = 1 << side.ordinal(), old = actual.getOrDefault(p,0);
                    assertEquals("duplicate face",0,old & bit);
                    actual.put(p,old | bit);
                });
                assertEquals(form + " r=" + radius + " y=" + y + " hit=" + hit,expected,actual);
            }
        }
    }

    @Test public void eraserRemovesOnlyMaskedCellsInsideTheBrushEvenWithFillOrSurfacePaintEnabled() {
        World floor = terrain((x,z) -> 64,p -> p.getX() < 0 ? Blocks.GRASS : Blocks.STONE);
        EditRequest r = dab("sphere","erase");
        r.settings.set(RADIUS,2);
        r.settings.set(FILL_ONLY,true);
        r.settings.set(PAINT_ON_BLOCKS,true);
        r.mask = Mask.ONLY;
        r.maskBlocks = java.util.Collections.singleton(Mask.sample(Blocks.STONE.getDefaultState()));
        BrushPlan result = plan(floor,r);
        java.util.Set<BlockPos> expected = new java.util.HashSet<>();
        for (int x=0;x<=2;x++) for (int y=-2;y<=0;y++) for (int z=-2;z<=2;z++)
            if (x*x+y*y+z*z <= 2.5*2.5) expected.add(HIT.add(x,y,z));
        assertEquals(expected,result.blocks.keySet());
        assertTrue(result.blocks.values().stream().allMatch(cell -> cell.state.getBlock()==Blocks.AIR));
    }

    @Test public void treeTrunksUseThePaintShapeSpacingAndGroundMask() {
        World floor = terrain((x,z) -> 64,p -> p.getX()<0 ? Blocks.STONE : Blocks.GRASS);
        EditRequest r = dab("circle","tree");
        r.settings.set(RADIUS,8);
        r.settings.set(SPACING,8);
        r.mask = Mask.ONLY;
        r.maskBlocks = java.util.Collections.singleton(Mask.sample(Blocks.GRASS.getDefaultState()));
        for (String form : new String[]{"circle","square"}) {
            r.settings.set(FORM,form);
            BrushPlan result = plan(floor,r);
            java.util.Set<BlockPos> roots = new java.util.HashSet<>();
            result.blocks.forEach((pos,cell) -> {
                if (pos.getY()==65 && cell.state.getBlock()==Blocks.LOG) roots.add(pos.down());
            });
            java.util.Set<BlockPos> expected = new java.util.HashSet<>();
            for (int x=0;x<=8;x+=8) for (int z=-8;z<=8;z+=8)
                if (form.equals("square") || x*x+z*z<=64) expected.add(HIT.add(x,0,z));
            assertEquals(form,expected,roots);
        }
        r.settings.set(STRENGTH,0);
        assertTrue(plan(floor,r).blocks.isEmpty());
    }

    @Test public void spherePlantsOneLayerOnMaskedGroundWithEitherPlacementMode() {
        World world = terrain((x,z) -> 64,p -> p.getX() < 1 ? Blocks.GRASS : Blocks.STONE);
        EditRequest r = dab("sphere","paint");
        r.settings.set(PAINT_ON_BLOCKS,true);
        r.mask = Mask.ONLY;
        r.maskBlocks = java.util.Collections.singleton(Block.getIdFromBlock(Blocks.GRASS));
        IBlockState grass = Blocks.TALLGRASS.getStateFromMeta(1);
        r.material = StructureData.encode(grass);
        for (boolean fill : new boolean[]{false,true}) {
            r.settings.set(FILL_ONLY,fill);
            BrushPlan result = plan(world,r);
            assertSame(grass,result.blocks.get(HIT.up()).state);
            assertTrue(result.blocks.keySet().stream().allMatch(p -> p.getY() == 65 && p.getX() < 1));
        }
        r.mask = Mask.EXCEPT;
        assertTrue(plan(world,r).blocks.isEmpty()); // Stone passes the mask but cannot sustain grass.
        r.material = StructureData.encode(Blocks.PLANKS.getDefaultState());
        BrushPlan inverse = plan(world,r);
        assertTrue(inverse.blocks.containsKey(HIT.east().up()));
        assertFalse(inverse.blocks.containsKey(HIT.up()));
    }

    @Test public void surfacePaintingFollowsTheHitFaceAndChecksMirroredSupport() {
        World world = terrain((x,z) -> x <= 0 ? 80 : 50);
        EditRequest r = dab("circle","paint");
        r.dab.face = EnumFacing.EAST;
        r.settings.set(PAINT_ON_BLOCKS,true);
        r.settings.set(RADIUS,0);
        r.settings.set(MIRROR,"x");
        r.dab.pivot = HIT.east(4);
        // The mirrored destination has no wall to paint on, even with the mask disabled.
        assertEquals(java.util.Collections.singleton(HIT.east()),plan(world,r).blocks.keySet());
    }

    @Test public void faceAnchorMovesTheVolumeAndSurfacePaintUsesTheFirstExposedLayer() {
        World floor = terrain((x,z) -> 64);
        EditRequest r = dab("sphere","paint");
        r.settings.set(RADIUS,1);
        r.settings.set(FACE_ANCHOR,true);
        for (EnumFacing face : EnumFacing.values()) {
            r.dab.face = face;
            BlockPos center = HIT.offset(face);
            assertEquals(center,new BrushRegion(r.settings,HIT,face).center);
            assertTrue(plan(floor,r).blocks.containsKey(center.offset(face)));
            assertFalse(plan(floor,r).blocks.containsKey(HIT.offset(face.getOpposite())));
        }
        r.dab.face = EnumFacing.UP;
        r.settings.set(PAINT_ON_BLOCKS,true);
        r.settings.set(RADIUS,0);
        for (boolean face : new boolean[]{false,true}) {
            r.settings.set(FACE_ANCHOR,face);
            assertEquals(java.util.Collections.singleton(HIT.up()),plan(floor,r).blocks.keySet());
        }
    }

    @Test public void ordinaryFilledSphereAlsoSkipsUnsupportedGrass() {
        World world = terrain((x,z) -> 64,p -> Blocks.GRASS);
        EditRequest r = dab("sphere","paint");
        r.settings.set(FILL_ONLY,true);
        r.material = StructureData.encode(Blocks.TALLGRASS.getStateFromMeta(1));
        BrushPlan result = plan(world,r);
        assertTrue(result.blocks.containsKey(HIT.up()));
        assertTrue(result.blocks.keySet().stream().allMatch(p -> p.getY() == 65));
    }

    @Test public void replacingSoilAndAirInOneStrokeCannotStackUnsupportedGrass() {
        World world = terrain((x,z) -> 64,p -> Blocks.GRASS);
        EditRequest r = dab("cube","paint");
        r.material = StructureData.encode(Blocks.TALLGRASS.getStateFromMeta(1));
        BrushPlan result = plan(world,r);
        assertFalse(result.blocks.isEmpty());
        for (BlockPos pos : result.blocks.keySet()) assertFalse(result.blocks.containsKey(pos.down()));
    }

    @Test public void ordinaryPaintVisitsEveryEligibleCellOfEachShape() {
        World world = terrain((x,z) -> 72,p -> {
            if (p.getY() == 64) return Blocks.AIR;
            return p.getX() < 1 ? Blocks.GRASS : Blocks.STONE;
        });
        Box selection = new Box(HIT.add(-3,-4,-2),HIT.add(4,4,3),
                dev.ksu.editor.tool.shape.BrushShape.SPHERE,1);
        for (String form : FORM.choices) for (EnumFacing face : EnumFacing.values()) {
            EditRequest r = dab(form,"paint");
            r.dab.face = face;
            r.maskBlocks = java.util.Collections.singleton(Block.getIdFromBlock(Blocks.GRASS));
            for (Mask mask : Mask.values()) for (boolean fill : new boolean[]{false,true}) {
                r.mask = mask;
                r.settings.set(FILL_ONLY,fill);
                BrushRegion region = new BrushRegion(r.settings,HIT,face);
                java.util.Set<BlockPos> expected = new java.util.HashSet<>();
                for (BlockPos p : BlockPos.getAllInBox(selection.min,selection.max)) {
                    Block block = world.getBlockState(p).getBlock();
                    if (selection.contains(p) && region.contains(p) && (!fill || block == Blocks.AIR)
                            && mask.accepts(Block.getIdFromBlock(block),r.maskBlocks)) expected.add(p);
                }
                BrushPlan result = BrushPlanner.plan(world,selection,r,Limits.UNLIMITED,BrushAssets.EMPTY,p -> {});
                assertEquals(form+" "+face+" "+mask+" fill="+fill,expected,result.blocks.keySet());
            }
        }
    }

    @Test public void sphereAtRadius26HasContinuousCapsInEveryDirection() {
        EditRequest r = dab("sphere","paint");
        r.settings.set(RADIUS,26);
        BrushRegion region = new BrushRegion(r.settings,HIT,EnumFacing.UP);
        for (EnumFacing normal : EnumFacing.VALUES) {
            BlockPos pole = HIT.offset(normal,26);
            assertFalse(region.contains(pole.offset(normal)));
            for (EnumFacing tangent : EnumFacing.VALUES) if (tangent.getAxis() != normal.getAxis()) {
                assertTrue(region.contains(pole.offset(tangent,5)));
                assertFalse(region.contains(pole.offset(tangent,6)));
            }
        }
    }

    @Test public void solidBrushesIncludeAirAndIgnoreHitFace() {
        World world = terrain((x,z) -> x <= 0 ? 64 : 62);
        for (String form : new String[]{"sphere","cube"}) {
            EditRequest r = dab(form,"paint");
            java.util.Set<BlockPos> reference = plan(world,r).blocks.keySet();
            assertEquals(form.equals("sphere") ? 389 : 729,reference.size());
            for (EnumFacing face : EnumFacing.values()) {
                r.dab.face = face;
                assertEquals(reference,plan(world,r).blocks.keySet());
            }
            r.mask = Mask.ONLY;
            r.maskBlocks = java.util.Collections.singleton(Block.getIdFromBlock(Blocks.AIR));
            assertTrue(plan(world,r).blocks.containsKey(HIT.up()));
            assertFalse(plan(world,r).blocks.containsKey(HIT));
        }
    }

    @Test public void surfaceModePaintsEveryMatchingExposedShelfInsideTheShape() {
        World world = terrain((x,z) -> 70,p -> {
            if (p.getY() != 62 && p.getY() != 65) return Blocks.AIR;
            return p.getX() == 0 ? Blocks.GRASS : Blocks.STONE;
        });
        EditRequest r = dab("sphere","paint");
        r.settings.set(PAINT_ON_BLOCKS,true);
        r.mask = Mask.ONLY;
        r.maskBlocks = java.util.Collections.singleton(Block.getIdFromBlock(Blocks.GRASS));
        BrushPlan plan = plan(world,r);
        assertTrue(plan.blocks.containsKey(HIT.down()));
        assertTrue(plan.blocks.containsKey(HIT.up(2)));
        for (BlockPos pos : plan.blocks.keySet()) {
            assertTrue(world.isAirBlock(pos));
            assertSame(Blocks.GRASS,world.getBlockState(pos.down()).getBlock());
        }
    }

    private BrushAssets stamp(char... codes) {
        dev.ksu.editor.structure.StructureData tree = new dev.ksu.editor.structure.StructureData(codes.length,1,1,codes);
        return new BrushAssets(java.util.Collections.emptyList(),java.util.Collections.singletonList(
                new BrushAssets.Stamp(tree,null,0,100,false,0,0,true,64)));
    }

    @Test public void airInOverlappingScatterStampsIsOptional() {
        World world = terrain((x,z) -> 64);
        EditRequest r = dab("circle","scatter");
        r.settings.set(RADIUS,1);
        r.settings.set(SPACING,1);
        BrushAssets stamps = stamp((char)0,(char)0,(char)dev.ksu.editor.structure.StructureData.encode(Blocks.BRICK_BLOCK.getDefaultState()));
        BrushPlan result = BrushPlanner.plan(world,null,r,Limits.UNLIMITED,stamps,p -> {});
        assertSame(Blocks.BRICK_BLOCK.getDefaultState(),result.blocks.get(HIT.up()).state);
        r.settings.set(INCLUDE_AIR,true);
        assertFalse(BrushPlanner.plan(world,null,r,Limits.UNLIMITED,stamps,p -> {}).blocks.containsKey(HIT.up()));
    }

    @Test public void maskOnStoneAdmitsTheWholeStructureAboveIt() {
        World world = terrain((x,z) -> 64);
        EditRequest r = dab("square","stamp");
        r.mask = Mask.ONLY;
        r.maskBlocks = java.util.Collections.singleton(Block.getIdFromBlock(Blocks.STONE));
        char log = (char) dev.ksu.editor.structure.StructureData.encode(Blocks.LOG.getDefaultState());
        BrushAssets stamps = stamp(log,log,log);
        assertEquals(3,BrushPlanner.plan(world,null,r,Limits.UNLIMITED,stamps,p -> {}).blocks.size());
        r.mask = Mask.EXCEPT;
        assertTrue(BrushPlanner.plan(world,null,r,Limits.UNLIMITED,stamps,p -> {}).blocks.isEmpty());
        r.mask = Mask.ONLY;
        r.maskBlocks = java.util.Collections.singleton(Block.getIdFromBlock(Blocks.DIRT));
        assertTrue(BrushPlanner.plan(world,null,r,Limits.UNLIMITED,stamps,p -> {}).blocks.isEmpty());
    }

    @Test public void maskedLowerFindsSoilUnderAnExcludedSolidCap() {
        World floor = terrain((x,z) -> 65,p -> p.getY()==65 ? Blocks.GLASS : Blocks.DIRT);
        EditRequest r = dab("sphere","lower");
        r.a = HIT.up();
        r.settings.set(STEP,1);
        r.mask = Mask.ONLY;
        r.maskBlocks = java.util.Collections.singleton(Mask.sample(Blocks.DIRT.getDefaultState()));
        BrushPlan result = plan(floor,r);
        assertTrue(result.blocks.containsKey(HIT));
        assertTrue(result.blocks.keySet().stream().allMatch(p -> p.getY()==64 && floor.getBlockState(p).getBlock()==Blocks.DIRT));
    }

    @Test public void emptyAndOversizedPaintStrokesReturnBeforeReadingTheWorld() {
        World floor = terrain((x,z) -> 0);
        EditRequest r = dab("cube","paint");
        r.settings.set(RADIUS,100000);
        BrushAssets zero = new BrushAssets(java.util.Collections.singletonList(
                new BrushAssets.Material(Blocks.STONE.getDefaultState(),0)),java.util.Collections.emptyList());
        assertTrue(BrushPlanner.plan(floor,null,r,Limits.UNLIMITED,zero,p -> fail("zero-weight read")).blocks.isEmpty());
        try {
            BrushPlanner.plan(floor,null,r,Limits.UNLIMITED,BrushAssets.EMPTY,p -> fail("oversized read"));
            fail("unbounded paint plan");
        } catch (BrushPlanner.InsufficientMemory expected) { }
        Box clip = new Box(HIT,HIT);
        assertEquals(java.util.Collections.singleton(HIT),BrushPlanner.plan(floor,clip,r,Limits.UNLIMITED,BrushAssets.EMPTY,p -> {}).blocks.keySet());
    }

    @Test public void treeJitterIsReproducibleBoundedAndIncludesNegativeCoordinates() {
        int spacing = 6;
        java.util.Set<BlockPos> cells = new java.util.HashSet<>();
        boolean offGrid = false;
        for (int x=-27; x<27; x++) for (int z=-27; z<27; z++) {
            BlockPos p = HIT.add(x,0,z);
            assertEquals(x%spacing==0 && z%spacing==0,TreeBrush.atSite(p,HIT,spacing,0,12));
            if (!TreeBrush.atSite(p,HIT,spacing,2,12)) continue;
            int gx = Math.floorDiv(x+3,spacing), gz = Math.floorDiv(z+3,spacing);
            assertTrue(Math.abs(x-gx*spacing)<=2 && Math.abs(z-gz*spacing)<=2);
            assertTrue(cells.add(new BlockPos(gx,0,gz)));
            assertTrue(TreeBrush.atSite(p,HIT,spacing,2,12));
            offGrid |= x%spacing!=0 || z%spacing!=0;
        }
        assertEquals(81,cells.size());
        assertTrue(offGrid);
    }

    private EditRequest dab(String form,String mode) {
        EditRequest r = new EditRequest(EditRequest.Action.APPLY,1);
        r.a = HIT;
        r.dab = new BrushDab();
        r.dab.face = EnumFacing.UP;
        r.settings = new ToolSettings(Tool.BRUSH);
        r.settings.set(MODE,mode);
        r.settings.set(FORM,form);
        r.settings.set(RADIUS,4);
        r.settings.set(STEP,8);
        r.material = StructureData.encode(Blocks.DIRT.getDefaultState());
        return r;
    }

    private BrushPlan plan(World world, EditRequest r) {
        return BrushPlanner.plan(world,null,r,Limits.UNLIMITED,BrushAssets.EMPTY,p -> {});
    }

    @Test public void paintAndSculptOnlyTouchCellsOfTheDisplayedFormAtACliff() {
        World world = terrain((x,z) -> x == 2 ? 99 : x == -2 ? 62 : 64);
        for (String form : FORM.choices) for (String operation : new String[]{"paint","raise","lower","smooth","raise.normal","lower.normal"}) {
            EditRequest r = dab(form,operation.split("\\.")[0]);
            if (operation.endsWith(".normal")) r.settings.set(DIRECTION,"normal");
            BrushRegion region = new BrushRegion(r.settings,HIT,r.dab.face);
            BrushPlan plan = plan(world,r);
            if (!operation.equals("smooth")) assertFalse(form+" "+operation,plan.blocks.isEmpty());
            for (BlockPos p : plan.blocks.keySet()) assertTrue(form+" "+operation+" "+p,region.contains(p));
            assertFalse(plan.blocks.containsKey(new BlockPos(2,99,0)));
        }
    }

    @Test public void coatingUsesOriginalSixSidedExposureAndMaskInPreviewAndApply() {
        World wall = terrain((x,z) -> x <= 0 ? 90 : 30, p -> p.getZ() == 0 ? Blocks.GRASS : Blocks.STONE);
        EditRequest r = dab("cube","paint");
        r.settings = new ToolSettings(Tool.COAT);
        r.settings.set(FORM,"cube");
        r.settings.set(RADIUS,2);
        r.mask = Mask.ONLY;
        r.maskBlocks = java.util.Collections.singleton(Mask.sample(Blocks.GRASS.getDefaultState()));
        for (String mode : CoatingBrush.MODE.choices) {
            r.settings.set(CoatingBrush.MODE,mode);
            BrushPlan server = plan(wall,r);
            assertTrue(server.blocks.containsKey(HIT));
            assertEquals(mode.equals("depth"),server.blocks.containsKey(HIT.west()));
            assertFalse(server.blocks.containsKey(HIT.east()));
            assertFalse(server.blocks.containsKey(HIT.north()));
            BrushPlanner preview = BrushPlanner.preview(wall,null,r,Limits.UNLIMITED,BrushAssets.EMPTY,false,p -> {});
            while (preview.step()) { }
            assertEquals(server.blocks.keySet(),preview.result().blocks.keySet());
        }
    }

    @Test public void biomePaintIncludesEmptyColumnsClipsSelectionAndTransmitsExtendedIds() {
        World voidWorld = terrain((x,z) -> 0);
        EditRequest r = dab("circle","biome");
        r.dab.biome = net.minecraft.world.biome.Biome.getIdForBiome(net.minecraft.init.Biomes.DESERT);
        Box selection = new Box(HIT,HIT.east(2).south(2));
        BrushPlan plan = BrushPlanner.plan(voidWorld,selection,r,Limits.UNLIMITED,BrushAssets.EMPTY,p -> {});
        assertEquals(9,plan.biomes.size());
        for (BlockPos pos : plan.biomes.keySet()) assertTrue(selection.contains(pos));
        r.mask = Mask.ONLY;
        r.maskBlocks = java.util.Collections.singleton(Mask.sample(Blocks.STONE.getDefaultState()));
        assertTrue(plan(voidWorld,r).biomes.isEmpty());
        r.dab.biome = 1003;
        io.netty.buffer.ByteBuf bytes = io.netty.buffer.Unpooled.buffer();
        try {
            r.dab.write(bytes);
            assertEquals(1003,BrushDab.read(bytes,Limits.UNLIMITED).biome);
        } finally { bytes.release(); }
    }

    @Test public void faceOrientationAndShapeControlTheOutlineAndActualPaintDepth() {
        World wall = terrain((x,z) -> x <= 0 ? 90 : 30);
        for (String form : FORM.choices) {
            EditRequest r = dab(form,"paint");
            r.dab.face = EnumFacing.EAST;
            BrushRegion region = new BrushRegion(r.settings,HIT,r.dab.face);
            BrushPlan plan = plan(wall,r);
            assertTrue(plan.blocks.containsKey(HIT));
            assertEquals(!region.footprint.flat,plan.blocks.containsKey(HIT.west(2)));
            for (BlockPos p : plan.blocks.keySet()) assertTrue(region.contains(p));
            assertEquals(0,region.outline().axis);
        }
    }

    @Test public void progressivePaintCoversTheWholeCircleAndSphere() {
        World floor = terrain((x,z) -> 64);
        for (String form : new String[]{"circle","sphere"}) {
            EditRequest r = dab(form,"paint");
            int radius = form.equals("circle") ? 54 : 16;
            r.settings.set(RADIUS,radius);
            BrushPlanner job = BrushPlanner.preview(floor,null,r,Limits.UNLIMITED,BrushAssets.EMPTY,false,p -> {});
            assertTrue(job.step());
            int initial = job.result().blocks.size();
            while (job.step()) { }
            BrushPlan actual = job.result();
            assertTrue(initial < actual.blocks.size());
            assertTrue(actual.blocks.size()>8192);
            assertTrue(actual.blocks.containsKey(HIT.east(radius)));
            assertFalse(actual.blocks.containsKey(HIT.east(radius).north(radius)));
            assertEquals(plan(floor,r).blocks.keySet(),actual.blocks.keySet());
        }
    }

    @Test public void texturedShellRetainsEveryExposedVoxelAndTheFutureInterior() {
        World floor = terrain((x,z) -> 64);
        EditRequest r = dab("sphere","paint");
        r.settings.set(RADIUS,51);
        BrushPlanner job = BrushPlanner.preview(floor,null,r,Limits.UNLIMITED,BrushAssets.EMPTY,true,p -> {});
        while (job.step()) { }
        BrushPlan shell = job.result();
        assertSame(Blocks.DIRT.getDefaultState(),shell.stateAt(HIT));
        assertFalse(shell.blocks.containsKey(HIT));
        for (EnumFacing f : EnumFacing.VALUES) assertTrue(shell.blocks.containsKey(HIT.offset(f,51)));
        assertNull(shell.stateAt(HIT.east(51).south(51)));
    }

    @Test public void missingChunkDoesNotDiscardOrStallTheLoadedPartsOfAStroke() {
        World floor = terrain((x,z) -> 64);
        for (boolean shell : new boolean[]{false,true}) {
            EditRequest r = dab("circle","paint");
            r.settings.set(RADIUS,35);
            BrushPlanner job = BrushPlanner.preview(floor,null,r,Limits.UNLIMITED,BrushAssets.EMPTY,shell,p -> {
                if ((p.getX()>>4)==0) throw BrushPlanner.MissingChunk.INSTANCE;
            });
            int steps = 0;
            boolean complete = false;
            while (!complete) {
                assertTrue(++steps < 20000);
                try { complete = !job.step(); }
                catch (BrushPlanner.MissingChunk skipped) { }
            }
            assertTrue(job.result().blocks.containsKey(HIT.east(35)));
            assertTrue(job.result().blocks.containsKey(HIT.west(35)));
            assertTrue(job.result().blocks.keySet().stream().noneMatch(p -> (p.getX()>>4)==0));
        }
    }

    @Test public void distantSelectionAndMaskedAirKeepTheirRealShape() {
        EditRequest r = dab("sphere","paint");
        r.settings.set(RADIUS,100);
        r.mask = Mask.ONLY;
        r.maskBlocks = java.util.Collections.singleton(0);
        BlockPos far = HIT.east(60);
        Box selection = new Box(far,far.up(2));
        BrushPlanner job = BrushPlanner.preview(terrain((x,z) -> 64),selection,r,Limits.UNLIMITED,BrushAssets.EMPTY,true,p -> {});
        while (job.step()) { }
        assertEquals(2,job.result().blocks.size());
        assertFalse(job.result().blocks.containsKey(far));
    }

    @Test public void flatRaiseAndRadiusZeroStillAddOneCellAboveTheHitLayer() {
        World floor = terrain((x,z) -> 64);
        for (String form : FORM.choices) {
            EditRequest r = dab(form,"raise");
            r.settings.set(RADIUS,0);
            assertEquals(java.util.Collections.singleton(HIT.up()),plan(floor,r).blocks.keySet());
        }
    }

    @Test public void instantLevelAndRepeatedLayersReachTheSameHeightBeyondAFlatFootprint() {
        for (int goal : new int[]{53,76}) {
            EditRequest r = dab("circle","level");
            r.settings.set(RADIUS,2);
            r.settings.set(HEIGHT_SOURCE,FIXED);
            r.settings.set(HEIGHT,goal);
            r.settings.set(STEP,3);
            int[] height = {64};
            World world = terrain((x,z) -> height[0]);
            r.settings.set(LEVEL_MODE,"instant");
            BrushPlan full = plan(world,r);
            assertEquals(13*Math.abs(goal-64),full.blocks.size());
            BrushPlanner preview = BrushPlanner.preview(world,null,r,Limits.UNLIMITED,BrushAssets.EMPTY,false,p -> {});
            while (preview.step()) { }
            assertEquals(full.blocks.keySet(),preview.result().blocks.keySet());

            r.settings.set(LEVEL_MODE,"layered");
            java.util.Set<BlockPos> layers = new java.util.HashSet<>();
            while (height[0] != goal) {
                int dy = Integer.signum(goal-height[0])*Math.min(3,Math.abs(goal-height[0]));
                BrushPlan layer = plan(world,r);
                assertEquals(13*Math.abs(dy),layer.blocks.size());
                layers.addAll(layer.blocks.keySet());
                height[0] += dy;
            }
            assertEquals(full.blocks.keySet(),layers);
            assertTrue(plan(world,r).blocks.isEmpty());
        }
    }

    @Test public void instantLevelClipsTallColumnsAndHonorsTheSurfaceMask() {
        EditRequest r = dab("circle","level");
        r.settings.set(HEIGHT,100);
        r.settings.set(LEVEL_MODE,"instant");
        r.mask = Mask.ONLY;
        r.maskBlocks = java.util.Collections.singleton(Mask.sample(Blocks.GRASS.getDefaultState()));
        Box clip = new Box(HIT,HIT.east(1).up(5));
        World floor = terrain((x,z) -> 64,p -> p.getX() == 0 ? Blocks.GRASS : Blocks.STONE);
        BrushPlan result = BrushPlanner.plan(floor,clip,r,Limits.UNLIMITED,BrushAssets.EMPTY,p -> {});
        assertEquals(5,result.blocks.size());
        for (int y=1; y<=5; y++) assertTrue(result.blocks.containsKey(HIT.up(y)));
    }

    @Test public void instantLevelHonorsColumnLimitBeforeApplication() {
        EditRequest r = dab("circle","level");
        r.settings.set(HEIGHT,80);
        r.settings.set(LEVEL_MODE,"instant");
        Limits limits = new Limits(java.util.Collections.singletonMap(Limits.LEVEL_STEP,5L));
        try {
            BrushPlanner.plan(terrain((x,z) -> 64),null,r,limits,BrushAssets.EMPTY,p -> {});
            fail("Expected server height limit");
        } catch (PathTool.Rejected limit) { assertEquals(PathTool.Problem.LIMIT,limit.reason); }
    }

    @Test public void excludedTerrainCannotSetTheLevelOrPullDownAnEligibleLedge() {
        World ledge = terrain((x,z) -> x == 0 ? 64 : 62,p -> p.getX() == 0 ? Blocks.STONE : Blocks.GRASS);
        EditRequest level = dab("cube","level");
        level.settings.set(HEIGHT_SOURCE,CURSOR);
        level.mask = Mask.ONLY;
        level.maskBlocks = java.util.Collections.singleton(Mask.sample(Blocks.GRASS.getDefaultState()));
        assertTrue(plan(ledge,level).blocks.isEmpty());
        level.settings.set(HEIGHT_SOURCE,FIXED);
        level.settings.set(HEIGHT,64);
        assertFalse(plan(ledge,level).blocks.isEmpty());
        EditRequest smooth = dab("cube","smooth");
        smooth.mask = Mask.ONLY;
        smooth.maskBlocks = java.util.Collections.singleton(Mask.sample(Blocks.STONE.getDefaultState()));
        assertTrue(plan(ledge,smooth).blocks.isEmpty());
    }

    @Test public void aWiderSmoothingNeighborhoodReachesBeyondTheNearestTerrace() {
        World ledge = terrain((x,z) -> Math.abs(x) <= 1 && Math.abs(z) <= 1 ? 64 : 60);
        EditRequest r = dab("cube","smooth");
        assertFalse(plan(ledge,r).blocks.containsKey(HIT));
        r.settings.set(SMOOTHING,3);
        assertTrue(plan(ledge,r).blocks.containsKey(HIT));
    }
}
