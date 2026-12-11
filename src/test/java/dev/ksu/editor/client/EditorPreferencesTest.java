package dev.ksu.editor.client;

import dev.ksu.editor.tool.Tool;
import dev.ksu.editor.tool.Limits;
import dev.ksu.editor.server.ServerRules;
import java.util.Collections;
import java.nio.file.Files;
import static dev.ksu.editor.tool.ToolParameters.*;
import java.io.File;
import java.lang.reflect.Field;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.fml.relauncher.FMLInjectionData;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class EditorPreferencesTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    private Field gameDirectory;
    private Object previousDirectory;

    @Before public void configureStandaloneForge() throws Exception {
        // Configuration resolves paths relative to the game directory supplied by LaunchWrapper.
        gameDirectory = FMLInjectionData.class.getDeclaredField("minecraftHome");
        gameDirectory.setAccessible(true);
        previousDirectory = gameDirectory.get(null);
        gameDirectory.set(null, temp.getRoot());
    }

    @After public void restoreDirectory() throws Exception {
        gameDirectory.set(null, previousDirectory);
    }

    @Test public void overlappingPressesTrackTheirOwnSeedsAndWaitForEveryReply() {
        Bootstrap.register();
        dev.ksu.editor.network.EditorReply open = new dev.ksu.editor.network.EditorReply(
                dev.ksu.editor.network.EditorReply.Result.OPENED,1,0);
        EditorModel model = new EditorModel(open,new EditorPreferences(new File(temp.getRoot(),"presses.cfg")));
        model.tool = Tool.BRUSH;
        BrushWorkspace b = model.brush;
        net.minecraft.util.math.BlockPos pos = net.minecraft.util.math.BlockPos.ORIGIN;
        dev.ksu.editor.tool.brush.BrushDab first = b.request(model,pos,null,true).dab;
        dev.ksu.editor.tool.brush.BrushDab second = b.request(model,pos,null,true).dab;
        assertNotEquals(first.seed,second.seed);
        assertNotNull(first.upload);
        assertNull(second.upload);
        assertTrue(b.reply(dev.ksu.editor.network.EditorReply.Result.BUSY));
        assertFalse(b.reply(dev.ksu.editor.network.EditorReply.Result.CHANGED));
        assertNotNull(b.request(model,pos,null,true).dab.upload);
    }

    @Test public void restoresTheActiveToolMaskAndWeightedVariantsOnlyInTheirOwnProfile() throws Exception {
        Bootstrap.register();
        dev.ksu.editor.network.EditorReply open = new dev.ksu.editor.network.EditorReply(
                dev.ksu.editor.network.EditorReply.Result.OPENED,1,0);
        File profile = new File(temp.getRoot(),"local.cfg");
        EditorModel first = new EditorModel(open,new EditorPreferences(profile));
        first.tool = Tool.BRUSH;
        IBlockState grass = Blocks.TALLGRASS.getStateFromMeta(1);
        first.material = grass;
        first.mask = dev.ksu.editor.tool.Mask.ONLY;
        first.maskBlocks = Collections.singleton(dev.ksu.editor.tool.Mask.sample(grass));
        first.brush.material(grass);
        first.brush.weight(26);
        first.preferences.saveWorkspace(first);
        EditorModel second = new EditorModel(open,new EditorPreferences(profile));
        assertEquals(Tool.BRUSH,second.tool);
        assertSame(grass,second.material);
        assertEquals(first.mask,second.mask);
        assertEquals(first.maskBlocks,second.maskBlocks);
        assertSame(grass,second.brush.assets.materials.get(0).state);
        assertEquals(26,second.brush.assets.materials.get(0).weight);
        EditorModel other = new EditorModel(open,new EditorPreferences(new File(temp.getRoot(),"remote.cfg")));
        assertEquals(Tool.SELECT,other.tool);
        assertTrue(other.maskBlocks.isEmpty());
        assertTrue(other.brush.assets.materials.isEmpty());
    }

    @Test public void paletteAndFlightSpeedRoundTripWithDistinctBlockVariants() throws Exception {
        Bootstrap.register();
        File file = temp.newFile("client.cfg");
        EditorPreferences prefs = new EditorPreferences(file);
        for (int colour = 0; colour < 16; colour++) prefs.remember(Blocks.WOOL.getStateFromMeta(colour));
        IBlockState blue = Blocks.WOOL.getStateFromMeta(11);
        prefs.remember(blue);
        prefs.changeSpeed(20);
        assertEquals(8, prefs.speed(), 0);
        prefs.changeSpeed(-20);
        assertEquals(0.25, prefs.speed(), 0);
        prefs.save();

        EditorPreferences restored = new EditorPreferences(file);
        assertEquals(prefs.recent(), restored.recent());
        assertEquals(10, restored.recent().size());
        assertSame(blue, restored.recent().get(0));
        assertEquals(0, restored.recent().lastIndexOf(blue));
        assertFalse(restored.recent().contains(Blocks.WOOL.getStateFromMeta(1)));
        assertEquals(0.25, restored.speed(), 0);
    }

    @Test public void editorScalePersistsAndFitsAfterWindowResize() throws Exception {
        File file = temp.newFile("scale.cfg");
        EditorPreferences prefs = new EditorPreferences(file);
        prefs.cycleScale(1920,1080);
        assertEquals(3,new EditorPreferences(file).scale(1920,1080));
        assertEquals(1,prefs.scale(640,320));
        assertEquals(3,prefs.scale(1920,1080));
    }

    @Test public void toolOptionsKeepIndependentValuesAcrossEditorSessions() throws Exception {
        File file = temp.newFile("options.cfg");
        EditorPreferences preferences = new EditorPreferences(file);
        preferences.settings(Tool.BRUSH).set(RADIUS, 8);
        preferences.settings(Tool.BRUSH).set(STEP, 6);
        preferences.settings(Tool.BRUSH).set(HEIGHT, 0);
        preferences.settings(Tool.BRUSH).set(dev.ksu.editor.tool.brush.BrushOptions.MODE, "level");
        preferences.settings(Tool.BRUSH).set(HEIGHT_SOURCE, CURSOR);
        preferences.settings(Tool.LINE).set(ADJACENT, false);
        preferences.save();

        EditorPreferences restored = new EditorPreferences(file);
        assertEquals(Integer.valueOf(8), restored.settings(Tool.BRUSH).get(RADIUS));
        assertEquals("level", restored.settings(Tool.BRUSH).get(dev.ksu.editor.tool.brush.BrushOptions.MODE));
        assertEquals(Integer.valueOf(6), restored.settings(Tool.BRUSH).get(STEP));
        assertFalse(HEIGHT.visible(restored.settings(Tool.BRUSH)));
        assertEquals(Integer.valueOf(0), restored.settings(Tool.BRUSH).get(HEIGHT));
        assertFalse(restored.settings(Tool.LINE).get(ADJACENT));
    }

    @Test public void smallerServerClampsThePanelAndPreservesThePreferredValueOnDisk() throws Exception {
        File file = temp.newFile("limits.cfg");
        EditorPreferences first = new EditorPreferences(file);
        first.settings(Tool.BRUSH).set(RADIUS, 74);
        first.save();
        Limits rules = new Limits(Collections.singletonMap("tools.brush.radius", 2L));
        EditorPreferences restricted = new EditorPreferences(file, rules);
        assertEquals(Integer.valueOf(2), restricted.settings(Tool.BRUSH).get(RADIUS));
        assertEquals(2, restricted.settings(Tool.BRUSH).maximum(RADIUS));
        assertEquals(Integer.valueOf(1), restricted.settings(Tool.LINE).get(DIAMETER));
        assertThrows(IllegalArgumentException.class, () -> restricted.settings(Tool.BRUSH).set(RADIUS, 3));
        assertFalse(first.settings(Tool.BRUSH).allowedBy(rules));
        restricted.save();
        assertEquals(Integer.valueOf(74), new EditorPreferences(file).settings(Tool.BRUSH).get(RADIUS));
    }

    @Test public void existingForgeRadiusIsMigratedOnce() throws Exception {
        File legacy = temp.newFile("ksueditor.cfg");
        Configuration cfg = new Configuration(legacy);
        cfg.get("editor", "editRadius", 96).set(70000);
        cfg.save();
        ServerRules.load(legacy);
        assertEquals(70000, ServerRules.reach());
        cfg.get("editor", "editRadius", 96).set(3);
        cfg.save();
        ServerRules.load(legacy);
        assertEquals(70000, ServerRules.reach());
        Files.write(new File(temp.getRoot(), ServerRules.FILE).toPath(), new byte[0]);
        ServerRules.load(legacy);
    }

    @Test public void invalidStoredOptionResetsOnlyItsOwnField() throws Exception {
        File file = temp.newFile("bad-options.cfg");
        Configuration cfg = new Configuration(file);
        cfg.get("tools.raise", "radius", "3").set("-1");
        cfg.get("tools.raise", "step", "1").set("5");
        cfg.get("tools.level", "height_source", FIXED).set("missing");
        cfg.save();

        EditorPreferences restored = new EditorPreferences(file);
        assertEquals(RADIUS.initial, restored.settings(Tool.BRUSH).get(RADIUS));
        assertEquals(Integer.valueOf(5), restored.settings(Tool.BRUSH).get(STEP));
        assertEquals(FIXED, restored.settings(Tool.BRUSH).get(HEIGHT_SOURCE));
        assertNull(restored.settings(Tool.BRUSH).get(HEIGHT));
    }

    @Test public void namedBrushPalettesRoundTripVariantsWeightsAndRussianNames() throws Exception {
        Bootstrap.register();
        File file = temp.newFile("palettes.cfg");
        EditorPreferences first = new EditorPreferences(file);
        dev.ksu.editor.tool.brush.BrushAssets.Material material =
                new dev.ksu.editor.tool.brush.BrushAssets.Material(Blocks.WOOL.getStateFromMeta(14),35);
        assertTrue(first.saveBrushPalette("Кирпич 2",Collections.singletonList(material)));
        assertFalse(first.saveBrushPalette("bad\"name",Collections.singletonList(material)));
        EditorPreferences restored = new EditorPreferences(file);
        assertEquals(Collections.singletonList("Кирпич 2"),restored.brushPaletteNames());
        dev.ksu.editor.tool.brush.BrushAssets.Material saved = restored.brushPalette("Кирпич 2",Limits.UNLIMITED).get(0);
        assertSame(material.state,saved.state);
        assertEquals(35,saved.weight);
    }

    @Test public void inventoryMaskIgnoresPlacementOrientationButKeepsItemVariants() {
        for (net.minecraft.block.Block block : new net.minecraft.block.Block[]{Blocks.VINE,Blocks.LADDER,Blocks.TORCH}) {
            ItemStack stack = new ItemStack(block);
            int sample = BlockInventory.maskSample(stack,BlockInventory.stateOf(stack));
            for (net.minecraft.block.state.IBlockState placed : block.getBlockState().getValidStates())
                assertTrue(dev.ksu.editor.tool.Mask.ONLY.accepts(placed,Collections.singleton(sample)));
        }
        ItemStack red = new ItemStack(Blocks.WOOL,1,14);
        int sample = BlockInventory.maskSample(red,BlockInventory.stateOf(red));
        assertFalse(dev.ksu.editor.tool.Mask.ONLY.accepts(Blocks.WOOL.getStateFromMeta(4),Collections.singleton(sample)));
    }

    @Test public void inventoryResolvesBlockVariantsAndPlacementOnlyMetadata() {
        Bootstrap.register();
        assertSame(Blocks.PISTON.getDefaultState(), BlockInventory.stateOf(new ItemStack(Blocks.PISTON)));
        assertSame(Blocks.WOOL.getStateFromMeta(14), BlockInventory.stateOf(new ItemStack(Blocks.WOOL, 1, 14)));
        assertNull(BlockInventory.stateOf(new ItemStack(Items.DIAMOND)));
        assertNull(BlockInventory.stateOf(ItemStack.EMPTY));
    }

    @Test public void paletteSkipsMissingBlocksAndMalformedMetadata() throws Exception {
        Bootstrap.register();
        File file = temp.newFile("old.cfg");
        Configuration config = new Configuration(file);
        config.get("palette", "recent", new String[0]).set(new String[]{"removed:block#0", "minecraft:stone#99",
                "bad", "minecraft:stone#oops", "minecraft:wool#3", "minecraft:wool#3"});
        config.save();
        EditorPreferences prefs = new EditorPreferences(file);
        assertEquals(1, prefs.recent().size());
        assertSame(Blocks.WOOL.getStateFromMeta(3), prefs.recent().get(0));
    }

    @Test public void foldAndUnfoldKeepTheFloatingHeaderInPlace() throws Exception {
        Configuration cfg = new Configuration(temp.newFile("fold.cfg"));
        FloatingPanel panel = new FloatingPanel("mask", 82, false, false, cfg);
        panel.begin("Mask");
        for (int i = 0; i < 4; i++) panel.row("", null, ItemStack.EMPTY, "", false, null);
        panel.layout(320, 240, false, 2);
        panel.move(110, 91, 320, 240);
        panel.folded = true;
        panel.layout(320, 240, false, 2);
        assertEquals(91, panel.y);
        panel.folded = false;
        panel.layout(320, 240, false, 2);
        assertEquals(91, panel.y);
    }

    @Test public void legacyPanelDefaultsDockAndCustomPositionsSurviveReload() throws Exception {
        File file = temp.newFile("layout.cfg");
        Configuration cfg = new Configuration(file);
        cfg.get("options", "x", 1.0).set(1.0);
        cfg.get("options", "y", 0.0).set(0.0);
        cfg.get("options", "width", 112).set(112);
        cfg.get("mask", "x", 0.5).set(0.5);
        cfg.get("mask", "y", 0.25).set(0.25);
        cfg.get("mask", "width", 102).set(102);
        FloatingPanel options = new FloatingPanel("options", 82, false, false, cfg);
        FloatingPanel mask = new FloatingPanel("mask", 82, false, true, cfg);
        options.begin("Options");
        options.layout(320, 240, false, 40);
        assertFalse(options.floating);
        assertEquals(FloatingPanel.MARGIN, options.x);
        assertEquals(40, options.y);
        assertEquals(82, options.w);
        assertTrue(mask.floating);
        assertEquals(102, mask.w);
        options.move(65, 77, 320, 240);
        options.save(cfg);
        cfg.save();
        FloatingPanel loaded = new FloatingPanel("options", 82, false, false, new Configuration(file));
        loaded.begin("Options");
        loaded.layout(320, 240, false, 40);
        assertTrue(loaded.floating);
        assertEquals(65, loaded.x);
        assertEquals(77, loaded.y);
    }
}
