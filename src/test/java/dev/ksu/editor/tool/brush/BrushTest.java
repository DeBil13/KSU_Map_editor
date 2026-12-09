package dev.ksu.editor.tool.brush;

import dev.ksu.editor.network.EditRequest;
import dev.ksu.editor.tool.Box;
import dev.ksu.editor.tool.Limits;
import dev.ksu.editor.tool.Tool;
import dev.ksu.editor.tool.ToolSettings;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.*;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import org.junit.BeforeClass;
import org.junit.Test;
import static org.junit.Assert.*;

public class BrushTest {
    @BeforeClass public static void blocks() { Bootstrap.register(); }

    private void columns(BrushFootprint shape,BlockPos p,EnumFacing face,dev.ksu.editor.tool.Box clip,BrushFootprint.Visitor visitor) {
        java.util.function.BooleanSupplier cursor = shape.columns(p,face,clip,visitor);
        while (cursor.getAsBoolean()) { }
    }

    @Test public void materialWeightsHaveExactEndpointsAndSkipZeroWidthIntervals() {
        net.minecraft.block.state.IBlockState stone = Blocks.STONE.getDefaultState(), dirt = Blocks.DIRT.getDefaultState();
        java.util.List<BrushAssets.Material> entries = new java.util.ArrayList<>();
        for (int i=0;i<500;i++) entries.add(new BrushAssets.Material(dirt,0));
        entries.add(new BrushAssets.Material(stone,1));
        BrushAssets one = new BrushAssets(entries,java.util.Collections.emptyList());
        assertSame(stone,one.paint(null,0));
        assertNull(one.paint(null,.01));
        entries.add(new BrushAssets.Material(dirt,99));
        BrushAssets hundred = new BrushAssets(entries,java.util.Collections.emptyList());
        assertSame(dirt,hundred.paint(null,.01));
        assertSame(dirt,hundred.paint(null,Math.nextDown(1.0)));
        entries.set(500,new BrushAssets.Material(stone,100));
        entries.set(501,new BrushAssets.Material(dirt,100));
        BrushAssets normalized = new BrushAssets(entries,java.util.Collections.emptyList());
        assertSame(stone,normalized.paint(null,Math.nextDown(.5)));
        assertSame(dirt,normalized.paint(null,.5));
        assertSame(stone,BrushAssets.EMPTY.paint(stone,.99));
    }

    @Test public void projectedFootprintFollowsHitFaceAndRespectsWorldHeight() {
        BlockPos centre = new BlockPos(-8,0,-11);
        BrushFootprint disk = new BrushFootprint("circle",2);
        Set<BlockPos> floor = new HashSet<>(), wall = new HashSet<>();
        columns(disk,centre,EnumFacing.UP,null,(p,d) -> floor.add(p));
        columns(disk,centre,EnumFacing.EAST,null,(p,d) -> wall.add(p));
        Set<BlockPos> single = new HashSet<>();
        columns(new BrushFootprint("sphere",0),centre,EnumFacing.WEST,null,(p,d) -> single.add(p));
        assertEquals(Collections.singleton(centre),single);
        assertEquals(13,floor.size());
        assertEquals(9,wall.size());
        assertFalse(floor.contains(centre.add(2,0,2)));
        assertTrue(wall.contains(centre.up(2)));
        Box clip = new Box(centre,centre.add(1,0,2));
        Set<BlockPos> partial = new HashSet<>();
        columns(disk,centre,EnumFacing.UP,clip,(p,d) -> partial.add(p));
        floor.retainAll(partial);
        assertEquals(floor,partial);
        assertEquals(5,partial.size());
        for (BlockPos p : partial) assertTrue(clip.contains(p));
    }

    @Test public void depthAndFalloffAreBoundedForAllShapesAndMaximumRadius() {
        for (String form : BrushOptions.FORM.choices) {
            BrushFootprint f = new BrushFootprint(form,8);
            assertTrue(f.depth(0) >= f.depth(8));
            assertEquals(80,f.coverage(0,80,50),0);
            assertTrue(f.coverage(8,80,50) < f.coverage(0,80,50));
            assertEquals(0,f.coverage(0,0,100),0);
            assertTrue(new BrushFootprint(form,Integer.MAX_VALUE).depth(0) > 0);
        }
        assertEquals(1,new BrushFootprint("square",8).depth(0));
        assertTrue(new BrushFootprint("sphere",8).depth(4) > new BrushFootprint("cone",8).depth(4));
    }

    @Test public void cleaningMobsPreservesPlacedArmorStands() {
        net.minecraft.entity.Entity stand = new net.minecraft.entity.item.EntityArmorStand(null);
        assertFalse(BrushPlanner.inGroup(stand,"mobs"));
        assertTrue(BrushPlanner.inGroup(stand,"other"));
        assertTrue(BrushPlanner.inGroup(stand,"all"));
    }

    @Test public void weightedEntriesSkipZeroAndIndependentStampIntensitiesLeaveEmptySites() {
        BrushAssets.Material stone = new BrushAssets.Material(Blocks.STONE.getDefaultState(),0);
        BrushAssets.Material dirt = new BrushAssets.Material(Blocks.DIRT.getDefaultState(),25);
        BrushAssets.Material grass = new BrushAssets.Material(Blocks.GRASS.getDefaultState(),75);
        BrushAssets.Stamp first = new BrushAssets.Stamp(null,Items.APPLE,0,20,false,0,0,true,64);
        BrushAssets.Stamp second = new BrushAssets.Stamp(null,Items.DIAMOND,0,30,true,4,2,false,19);
        BrushAssets assets = new BrushAssets(Arrays.asList(stone,dirt,grass),Arrays.asList(first,second));
        assertSame(dirt.state,assets.paint(stone.state,0));
        assertSame(grass.state,assets.paint(stone.state,.25));
        BrushAssets sparse = new BrushAssets(Collections.singletonList(dirt),Collections.emptyList());
        assertSame(dirt.state,sparse.paint(stone.state,.249));
        assertNull(sparse.paint(stone.state,.25));
        assertNull(sparse.paint(stone.state,.99));
        assertSame(first,assets.stamp(.1));
        assertSame(second,assets.stamp(.2));
        assertNull(assets.stamp(.5));
        assertNull(new BrushAssets(Collections.singletonList(stone),Collections.emptyList()).paint(dirt.state,.8));
    }

    @Test public void dabKeepsSeedPivotFaceAndIndependentAssetSettingsAcrossNetwork() {
        EditRequest sent = new EditRequest(EditRequest.Action.APPLY,42);
        sent.settings = new ToolSettings(Tool.BRUSH);
        sent.settings.set(BrushOptions.MODE,"scatter");
        sent.dab = new BrushDab();
        sent.dab.seed = -1024; sent.dab.revision = 4; sent.dab.face = EnumFacing.WEST;
        sent.dab.pivot = new BlockPos(-3,64,4); sent.dab.biome = 19;
        sent.dab.upload = new BrushAssets(Collections.singletonList(new BrushAssets.Material(Blocks.WOOL.getStateFromMeta(14),18)),
                Arrays.asList(new BrushAssets.Stamp(null,Items.DYE,6,17,true,2,3,false,109),
                        new BrushAssets.Stamp(null,Items.APPLE,0,76,false,1,0,true,0)));
        ByteBuf bytes = Unpooled.buffer();
        try {
            sent.toBytes(bytes);
            EditRequest decoded = new EditRequest();
            decoded.read(bytes.duplicate(),Limits.UNLIMITED);
            assertSame(Tool.BRUSH,decoded.settings.tool);
            BrushDab dab = decoded.dab;
            assertEquals(sent.dab.seed,dab.seed);
            assertEquals(4,dab.revision);
            assertSame(EnumFacing.WEST,dab.face);
            assertEquals(19,dab.biome);
            assertEquals(sent.dab.pivot,dab.pivot);
            BrushAssets.Stamp entry = dab.upload.stamps.get(0);
            assertEquals(2,dab.upload.stamps.size());
            assertSame(Items.DYE,entry.item);
            assertTrue(entry.turn); assertFalse(entry.surface);
            assertEquals(6,entry.metadata); assertEquals(17,entry.intensity);
            assertEquals(2,entry.spreadXZ); assertEquals(3,entry.spreadY); assertEquals(109,entry.height);
            assertEquals(76,dab.upload.stamps.get(1).intensity);
            assertSame(Blocks.WOOL.getStateFromMeta(14),dab.upload.materials.get(0).state);
            assertEquals(18,dab.upload.materials.get(0).weight);
            for (String key : Arrays.asList(Limits.ASSET_BYTES,Limits.STAMP_XZ,Limits.STAMP_Y)) {
                EditRequest denied = new EditRequest();
                denied.read(bytes.duplicate(),new Limits(Collections.singletonMap(key,1L)));
                assertNull(denied.settings);
            }
        } finally { bytes.release(); }
    }
}
