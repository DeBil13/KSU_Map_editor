package dev.ksu.editor.tool.brush;

import dev.ksu.editor.network.EditRequest;
import dev.ksu.editor.structure.StructureData;
import dev.ksu.editor.tool.Box;
import dev.ksu.editor.tool.Limits;
import dev.ksu.editor.tool.Mask;
import dev.ksu.editor.tool.PathTool;
import dev.ksu.editor.tool.Tool;
import dev.ksu.editor.tool.ToolSettings;
import java.util.Collections;
import java.util.function.Function;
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
import static org.junit.Assert.*;

public class SculptBrushTest {
    private static final BlockPos HIT = new BlockPos(0,64,0);
    @BeforeClass public static void bootstrap() { Bootstrap.register(); }

    private World world(Function<BlockPos,IBlockState> voxels) {
        return new World(null,null,new WorldProviderSurface(),null,false) {
            @Override protected IChunkProvider createChunkProvider() { return null; }
            @Override protected boolean isChunkLoaded(int x,int z,boolean allowEmpty) { return true; }
            @Override public IBlockState getBlockState(BlockPos pos) { return voxels.apply(pos.subtract(HIT)); }
            @Override public boolean isAirBlock(BlockPos p) { return getBlockState(p).getBlock()==Blocks.AIR; }
        };
    }

    private EditRequest request(String mode) {
        EditRequest r = new EditRequest(EditRequest.Action.APPLY,1);
        r.a = r.b = HIT;
        r.settings = new ToolSettings(Tool.SCULPT);
        r.settings.set(SculptBrush.MODE,mode);
        r.dab = new BrushDab();
        r.dab.face = EnumFacing.EAST;
        r.mask = Mask.OFF;
        return r;
    }

    private BrushPlan plan(World w, EditRequest r) {
        return BrushPlanner.plan(w,null,r,Limits.UNLIMITED,BrushAssets.EMPTY,p -> {});
    }

    @Test public void polishPreservesThinPlanesAndTrimsProtrusionsOnEveryFace() {
        IBlockState solid = Blocks.STONE.getDefaultState(), air = Blocks.AIR.getDefaultState();
        for (EnumFacing face : EnumFacing.VALUES) {
            EditRequest r = request("polish");
            r.dab.face = face;
            BlockPos normal = new BlockPos(face.getDirectionVec());
            Function<BlockPos,IBlockState> sheet = p -> p.getX()*normal.getX()+p.getY()*normal.getY()
                    +p.getZ()*normal.getZ() == 0 ? solid : air;
            assertTrue(plan(world(sheet),r).blocks.isEmpty());
            BrushPlan result = plan(world(p -> p.equals(normal) ? solid : sheet.apply(p)),r);
            assertSame(air,result.blocks.get(HIT.add(normal)).state);
            assertTrue(result.blocks.keySet().stream().noneMatch(p -> sheet.apply(p.subtract(HIT))==solid));
        }
    }

    @Test public void polishBlendsTouchingSpheresAndMatchesThePreview() {
        IBlockState wool = Blocks.WOOL.getStateFromMeta(9);
        World w = world(p -> {
            int x = Math.abs(p.getX())-4;
            return x*x+p.getY()*p.getY()+p.getZ()*p.getZ()<=16 ? wool : Blocks.AIR.getDefaultState();
        });
        EditRequest r = request("polish");
        BrushPlan result = plan(w,r);
        for (BlockPos p : new BlockPos[]{HIT.up(),HIT.down(),HIT.north(),HIT.south()})
            assertSame(wool,result.blocks.get(p).state);
        assertFalse(result.blocks.containsKey(HIT));
        BrushPlanner job = BrushPlanner.preview(w,null,r,Limits.UNLIMITED,BrushAssets.EMPTY,false,p -> {});
        while (job.step()) { }
        BrushPlan preview = job.result();
        assertEquals(result.blocks.keySet(),preview.blocks.keySet());
        result.blocks.forEach((p,c) -> assertSame(c.state,preview.blocks.get(p).state));
    }

    @Test public void everyPassReadsTheOriginalWallAndRespectsDestinationMaskAndClip() {
        IBlockState wool = Blocks.WOOL.getStateFromMeta(11), air = Blocks.AIR.getDefaultState();
        World wall = world(p -> p.getX()<=0 ? wool : air);
        EditRequest r = request("grow");
        r.mask = Mask.ONLY;
        r.maskBlocks = Collections.singleton(Mask.sample(wool));
        assertTrue(plan(wall,r).blocks.isEmpty());
        r.maskBlocks = Collections.singleton(Mask.sample(air));
        BrushPlan grow = plan(wall,r);
        assertFalse(grow.blocks.isEmpty());
        grow.blocks.forEach((p,c) -> { assertEquals(1,p.getX()); assertSame(wool,c.state); });
        r.settings.set(SculptBrush.MATERIAL,"active");
        r.material = StructureData.encode(Blocks.PLANKS.getStateFromMeta(2));
        Box clip = new Box(HIT.east(),HIT.east());
        BrushPlan selected = BrushPlanner.plan(wall,clip,r,Limits.UNLIMITED,BrushAssets.EMPTY,p -> {});
        assertEquals(Collections.singleton(HIT.east()),selected.blocks.keySet());
        assertSame(Blocks.PLANKS.getStateFromMeta(2),selected.blocks.get(HIT.east()).state);
        r.settings.set(SculptBrush.MODE,"carve");
        assertTrue(plan(wall,r).blocks.isEmpty());
        r.maskBlocks = Collections.singleton(Mask.sample(wool));
        r.settings.set(FILL_ONLY,true);
        BrushPlan cut = plan(wall,r);
        assertFalse(cut.blocks.isEmpty());
        cut.blocks.forEach((p,c) -> { assertEquals(0,p.getX()); assertSame(air,c.state); });
    }

    @Test public void pointGrowthMirrorsAtPivotAndRespectsWorldHeightStrengthAndLimits() {
        World wall = world(p -> Math.abs(p.getX())==2 ? Blocks.STONE.getDefaultState() : Blocks.AIR.getDefaultState());
        EditRequest r = request("grow");
        r.settings.set(RADIUS,0);
        r.a = HIT.east(2);
        r.dab.pivot = HIT;
        r.settings.set(BrushOptions.MIRROR,"x");
        assertEquals(2,plan(wall,r).blocks.size());
        assertTrue(plan(wall,r).blocks.containsKey(HIT.west(3)));
        r.settings.set(BrushOptions.STRENGTH,0);
        assertTrue(plan(wall,r).blocks.isEmpty());
        r.settings.set(BrushOptions.STRENGTH,100);
        Limits one = new Limits(Collections.singletonMap(Limits.BLOCKS,1L));
        assertThrows(PathTool.Rejected.class,() -> BrushPlanner.plan(wall,null,r,one,BrushAssets.EMPTY,p -> {}));
        r.a = new BlockPos(2,255,0);
        r.dab.face = EnumFacing.UP;
        assertTrue(plan(wall,r).blocks.isEmpty());
    }

    @Test public void carvingAndGrowingLeaveMachinesAlone() {
        World machine = world(p -> p.equals(BlockPos.ORIGIN) ? Blocks.CHEST.getDefaultState() : Blocks.AIR.getDefaultState());
        assertTrue(plan(machine,request("grow")).blocks.isEmpty());
        assertTrue(plan(machine,request("carve")).blocks.isEmpty());
    }
}
