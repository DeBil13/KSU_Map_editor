package dev.ksu.editor.structure;

import dev.ksu.editor.tool.Limits;
import dev.ksu.editor.tool.BlockPolicy;
import dev.ksu.editor.tool.BlockRoutes;
import java.util.Properties;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.io.*;
import java.util.Collections;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.*;
import org.junit.BeforeClass;
import org.junit.Test;
import static org.junit.Assert.*;

public class LitematicIOTest {
    @BeforeClass public static void bootstrap() { Bootstrap.register(); }

    private NBTTagCompound pos(int x,int y,int z) {
        NBTTagCompound t = new NBTTagCompound();
        t.setInteger("x",x); t.setInteger("y",y); t.setInteger("z",z);
        return t;
    }
    private NBTTagCompound region(int x,int dx,long[] packed,String... names) {
        NBTTagCompound region = new NBTTagCompound();
        region.setTag("Position",pos(x,9,-8));
        region.setTag("Size",pos(dx,1,1));
        NBTTagList palette = new NBTTagList();
        for (String name : names) {
            NBTTagCompound entry = new NBTTagCompound();
            entry.setString("Name",name);
            palette.appendTag(entry);
        }
        region.setTag("BlockStatePalette",palette);
        region.setTag("BlockStates",new NBTTagLongArray(packed));
        return region;
    }

    private InputStream file(int version,NBTTagCompound... entries) throws IOException {
        return versionedFile(version,0,entries);
    }

    private InputStream versionedFile(int version,int dataVersion,NBTTagCompound... entries) throws IOException {
        NBTTagCompound root = new NBTTagCompound(), regions = new NBTTagCompound();
        if (dataVersion != 0) root.setInteger("MinecraftDataVersion",dataVersion);
        for (int i=0; i<entries.length; i++) regions.setTag("Area "+i,entries[i]);
        root.setTag("Regions",regions);
        root.setInteger("Version",version);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        CompressedStreamTools.writeCompressed(root,out);
        return new ByteArrayInputStream(out.toByteArray());
    }

    private Limits withRoutes(Properties config) {
        return new Limits(Collections.emptyMap(),new BlockPolicy(false,Collections.emptyList(),BlockRoutes.parse(config)));
    }

    @Test public void reusedNamesDependOnMinecraftDataVersionNotTheLitematicFormat() throws Exception {
        Properties config = new Properties();
        try (InputStream in = getClass().getResourceAsStream("/ksu-editor-blocks.properties")) { config.load(in); }
        Limits limits = withRoutes(config);
        NBTTagCompound area = region(0,1,new long[]{0},"minecraft:grass");
        for (int dataVersion : new int[]{0,1343,1519,3465}) {
            StructureData result = LitematicIO.read(versionedFile(6,dataVersion,area),false,limits).data;
            assertEquals(StructureData.encode(dataVersion < 1519 ? Blocks.GRASS.getDefaultState()
                    : Blocks.TALLGRASS.getStateFromMeta(1)),result.code(0));
        }
    }

    @Test public void flattenedIdsKeepVariantsOrientationAndUnsupportedCellsForReview() throws Exception {
        Properties config = new Properties();
        try (InputStream in = getClass().getResourceAsStream("/ksu-editor-blocks.properties")) { config.load(in); }
        NBTTagCompound area = region(0,6,new long[]{0 | 1<<3 | 2<<6 | 3<<9 | 4<<12 | 5<<15},
                "minecraft:red_wool","minecraft:birch_log","minecraft:dark_oak_slab",
                "minecraft:spruce_leaves","minecraft:deepslate","minecraft:grass_block");
        NBTTagList palette = area.getTagList("BlockStatePalette",10);
        NBTTagCompound log = new NBTTagCompound(), slab = new NBTTagCompound(), leaves = new NBTTagCompound();
        log.setString("axis","x");
        slab.setString("type","top"); slab.setString("waterlogged","false");
        leaves.setString("persistent","true"); leaves.setString("distance","2");
        palette.getCompoundTagAt(1).setTag("Properties",log);
        palette.getCompoundTagAt(2).setTag("Properties",slab);
        palette.getCompoundTagAt(3).setTag("Properties",leaves);
        SchematicImport result = LitematicIO.read(file(6,area),false,withRoutes(config));
        assertEquals(Collections.singletonMap("minecraft:deepslate",1L),result.missing);
        assertEquals(StructureData.encode(Blocks.WOOL.getStateFromMeta(14)),result.data.code(0));
        assertEquals(StructureData.encode(Blocks.LOG.getStateFromMeta(6)),result.data.code(1));
        assertEquals(StructureData.encode(Blocks.WOODEN_SLAB.getStateFromMeta(13)),result.data.code(2));
        assertEquals(StructureData.encode(Blocks.LEAVES.getStateFromMeta(5)),result.data.code(3));
        assertTrue(result.data.skipped(4));
        assertEquals(StructureData.encode(Blocks.GRASS.getDefaultState()),result.data.code(5));
    }

    @Test public void routesAreSingleHopAndUnresolvedTargetsDoNotTurnIntoAir() throws Exception {
        Properties config = new Properties();
        config.setProperty("route.a","other:block -> minecraft:wool#4");
        config.setProperty("route.b","minecraft:wool -> missing:target#0");
        config.setProperty("route.c","other:bad -> minecraft:stone#15");
        config.setProperty("route.d","other:invalid -> minecraft:stone#16");
        NBTTagCompound area = region(0,4,new long[]{228},"other:block","minecraft:wool","other:bad","other:invalid");
        SchematicImport result = LitematicIO.read(file(6,area),false,withRoutes(config));
        assertEquals(StructureData.encode(Blocks.WOOL.getStateFromMeta(4)),result.data.code(0));
        assertEquals(3,result.missing.size());
        for (int i=1;i<4;i++) assertTrue(result.data.skipped(i));
    }

    @Test public void classicImportRoutesOnlyNamedIdsAndPreservesUnmappedMetadata() throws Exception {
        Properties config = new Properties();
        config.setProperty("route.one","other:red -> minecraft:wool#14");
        NBTTagCompound root = new NBTTagCompound(), mapping = new NBTTagCompound();
        root.setShort("Width",(short)4); root.setShort("Height",(short)1); root.setShort("Length",(short)1);
        root.setByteArray("Blocks",new byte[]{1,2,3,5});
        root.setByteArray("Data",new byte[]{7,0,4,2});
        mapping.setShort("other:red",(short)1);
        mapping.setShort("other:missing",(short)2);
        mapping.setShort("minecraft:wool",(short)3);
        root.setTag("SchematicaMapping",mapping);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        CompressedStreamTools.writeCompressed(root,out);
        SchematicImport result = SchematicIO.readImport(new ByteArrayInputStream(out.toByteArray()),false,withRoutes(config));
        assertEquals(StructureData.encode(Blocks.WOOL.getStateFromMeta(14)),result.data.code(0));
        assertEquals(Collections.singletonMap("other:missing",1L),result.missing);
        assertTrue(result.data.skipped(1));
        assertEquals(StructureData.encode(Blocks.WOOL.getStateFromMeta(4)),result.data.code(2));
        assertEquals(StructureData.encode(Blocks.PLANKS.getStateFromMeta(2)),result.data.code(3));
    }

    @Test public void signedRegionsHolesAirAndMissingCellsSurviveImportAndTransfer() throws Exception {
        NBTTagCompound first = region(-3,-3,new long[]{9},"minecraft:air","minecraft:stone","missing:lamp","missing:unused");
        NBTTagCompound last = region(1,1,new long[]{0},"minecraft:dirt");
        SchematicImport result = LitematicIO.read(file(4,first,last),false,Limits.UNLIMITED);
        assertEquals(Collections.singletonMap("missing:lamp",1L),result.missing);
        StructureData structure = result.data;
        assertEquals(7,structure.width);
        assertEquals(StructureData.encode(Blocks.STONE.getDefaultState()),structure.code(0));
        assertTrue(structure.skipped(1));
        assertFalse(structure.skipped(2)); // explicit air clears a cell in replace mode
        assertTrue(structure.skipped(3)); // gap between regions leaves the world alone
        assertEquals(4,structure.skippedCount());
        assertEquals(StructureData.encode(Blocks.DIRT.getDefaultState()),structure.code(6));
        ByteBuf buf = Unpooled.buffer();
        try {
            structure.write(buf);
            assertTrue(structure.sameBlocks(StructureData.readImport(buf,Limits.UNLIMITED)));
        } finally { buf.release(); }
    }

    @Test public void threeBitPaletteCrossesAWordAndReadsActualBlockProperties() throws Exception {
        NBTTagCompound region = region(0,22,new long[]{Long.MIN_VALUE,2},"minecraft:air","minecraft:stone",
                "minecraft:dirt","minecraft:grass","minecraft:wool","minecraft:log");
        NBTTagCompound props = new NBTTagCompound();
        props.setString("variant","spruce"); props.setString("axis","x");
        region.getTagList("BlockStatePalette",10).getCompoundTagAt(5).setTag("Properties",props);
        StructureData data = LitematicIO.read(file(7,region),false,Limits.UNLIMITED).data;
        assertEquals(0,data.code(20));
        assertEquals(StructureData.encode(Blocks.LOG.getStateFromMeta(5)),data.code(21));
        props.setString("axis","diagonal");
        assertTrue(LitematicIO.read(file(7,region),false,Limits.UNLIMITED).data.skipped(21));
    }

    @Test public void dryModernStairsKeepTheirOrientationAndWaterloggedStairsRequireReview() throws Exception {
        NBTTagCompound region = region(0,1,new long[]{0},"minecraft:oak_stairs");
        NBTTagCompound props = new NBTTagCompound();
        props.setString("waterlogged","false"); props.setString("facing","west");
        region.getTagList("BlockStatePalette",10).getCompoundTagAt(0).setTag("Properties",props);
        SchematicImport dry = LitematicIO.read(file(6,region),false,Limits.UNLIMITED);
        assertTrue(dry.missing.isEmpty());
        assertEquals(net.minecraft.util.EnumFacing.WEST, StructureData.decode(dry.data.code(0))
                .getValue(net.minecraft.block.BlockStairs.FACING));
        props.setString("waterlogged","true");
        assertTrue(LitematicIO.read(file(6,region),false,Limits.UNLIMITED).data.skipped(0));
    }

    @Test public void tilesAndEntitiesFollowTheExistingOrdinaryBlocksOption() throws Exception {
        for (int version : new int[]{1,4,6,7}) {
            NBTTagCompound region = region(0,1,new long[]{0},"minecraft:chest");
            NBTTagCompound tile = pos(0,0,0);
            tile.setString("id","minecraft:chest"); tile.setString("CustomName","Hello");
            NBTTagCompound entry = version == 1 ? pos(0,0,0) : tile;
            if (version == 1) entry.setTag("TileNBT",tile);
            NBTTagList tiles = new NBTTagList(); tiles.appendTag(entry); region.setTag("TileEntities",tiles);
            StructureData data = LitematicIO.read(file(version,region),false,Limits.UNLIMITED).data;
            assertEquals("Hello",data.tile(0).getString("CustomName"));
            NBTTagList entities = new NBTTagList(); entities.appendTag(pos(0,0,0)); region.setTag("Entities",entities);
            assertEquals("entities",assertThrows(SchematicIO.Problem.class,() -> LitematicIO.read(file(version,region),
                    false,Limits.UNLIMITED)).key);
            assertTrue(LitematicIO.read(file(version,region),true,Limits.UNLIMITED).data.skipped(0));
        }
    }

    @Test public void corruptIndicesTruncationAndOversizedEnvelopesAreRejectedBeforePlacement() throws Exception {
        NBTTagCompound region = region(0,1,new long[]{3},"minecraft:air");
        assertEquals("format",assertThrows(SchematicIO.Problem.class,() -> LitematicIO.read(file(6,region),false,Limits.UNLIMITED)).key);
        region.setTag("BlockStates",new NBTTagLongArray(new long[0]));
        assertEquals("format",assertThrows(SchematicIO.Problem.class,() -> LitematicIO.read(file(6,region),false,Limits.UNLIMITED)).key);
        NBTTagCompound a = region(-100,1,new long[]{0},"minecraft:stone");
        NBTTagCompound b = region(100,1,new long[]{0},"minecraft:stone");
        Limits limits = new Limits(Collections.singletonMap(Limits.VOLUME,100L));
        assertEquals("size",assertThrows(SchematicIO.Problem.class,() -> LitematicIO.read(file(6,a,b),false,limits)).key);
        assertEquals("liteVersion",assertThrows(SchematicIO.Problem.class,() -> LitematicIO.read(file(99,a),false,limits)).key);
    }
}
