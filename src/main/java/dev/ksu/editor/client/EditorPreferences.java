package dev.ksu.editor.client;

import dev.ksu.editor.tool.Limits;
import dev.ksu.editor.tool.Tool;
import dev.ksu.editor.tool.brush.BrushAssets;
import dev.ksu.editor.tool.ToolParameter;
import dev.ksu.editor.tool.ToolSettings;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.EnumMap;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.fml.common.Loader;
import dev.ksu.editor.tool.ToolParameters;

/** Client-local preferences shared by worlds, with registry names that survive ID remapping. */
final class EditorPreferences {
    static final int PALETTE_SIZE = 10;
    private static final double[] SPEEDS = {0.25, 0.5, 1, 2, 4, 8};
    private final Configuration config;
    private final List<IBlockState> recent = new ArrayList<>();
    private final EnumMap<Tool, ToolSettings> tools = new EnumMap<>(Tool.class);
    private int speed, preferredScale;
    int scale(int displayWidth,int displayHeight) {
        return Math.min(preferredScale,maxScale(displayWidth,displayHeight));
    }
    private int maxScale(int width,int height) { return Math.max(1,Math.min(4,Math.min(width/320,height/200))); }
    void cycleScale(int width,int height) {
        preferredScale = scale(width,height) % maxScale(width,height) + 1;
        config.get("interface","scale",2).set(preferredScale);
        config.save();
    }

    EditorPreferences(Limits limits) {
        this(new File(Loader.instance().getConfigDir(), "ksu-editor-client.cfg"), limits);
    }

    EditorPreferences(File file) { this(file, Limits.UNLIMITED); }

    EditorPreferences(File file, Limits limits) {
        config = new Configuration(file);
        config.load();
        for (Tool tool : Tool.values()) {
            ToolSettings settings = new ToolSettings(tool, limits);
            tools.put(tool, settings);
            for (ToolParameter<?> p : tool.parameters) {
                String fallback = settings.preferred(p);
                String legacy = p == ToolParameters.HEIGHT || p == ToolParameters.HEIGHT_SOURCE ? "tools.level" : "tools.raise";
                if (tool.brush && config.hasKey(legacy,p.id)) fallback = config.get(legacy,p.id,fallback).getString();
                String text = config.get("tools." + tool.id, p.id, fallback).getString();
                try { settings.restore(p, text); }
                catch (IllegalArgumentException malformed) { /* Keep this field's default. */ }
            }
        }
        preferredScale = config.getInt("scale","interface",2,1,4,"Editor pixels per UI unit");
        speed = config.getInt("speed", "camera", 2, 0, SPEEDS.length - 1, "");
        for (String entry : config.get("palette", "recent", new String[0]).getStringList()) {
            IBlockState state = decode(entry);
            if (state != null && !recent.contains(state)) recent.add(state);
            if (recent.size() == PALETTE_SIZE) break;
        }
    }

    ToolSettings settings(Tool tool) { return tools.get(tool); }

    double speed() { return SPEEDS[speed]; }

    String speedLabel() {
        double value = speed();
        return (value >= 1 ? Integer.toString((int) value) : Double.toString(value)) + "×";
    }

    void changeSpeed(int delta) {
        speed = MathHelper.clamp(speed + delta, 0, SPEEDS.length - 1);
    }

    List<IBlockState> recent() { return Collections.unmodifiableList(recent); }

    void remember(IBlockState state) {
        Block block = state.getBlock();
        IBlockState stored = block.getStateFromMeta(block.getMetaFromState(state));
        recent.remove(stored);
        recent.add(0, stored);
        if (recent.size() > PALETTE_SIZE) recent.remove(PALETTE_SIZE);
    }

    private static final String BRUSH_PALETTES = "brushpalettes";

    List<String> brushPaletteNames() {
        List<String> names = new ArrayList<>(config.getCategory(BRUSH_PALETTES).keySet());
        names.sort(String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    boolean saveBrushPalette(String name, List<BrushAssets.Material> materials) {
        if (name.isEmpty() || name.length() > 48 || !name.codePoints().allMatch(c ->
                Character.isLetterOrDigit(c) || c == ' ' || c == '_' || c == '-')) return false;
        String[] values = new String[materials.size()];
        for (int i=0; i<values.length; i++) {
            BrushAssets.Material m = materials.get(i);
            Block block = m.state.getBlock();
            values[i] = block.getRegistryName()+"#"+block.getMetaFromState(m.state)+"@"+m.weight;
        }
        config.get(BRUSH_PALETTES,name,new String[0]).set(values);
        config.save();
        return true;
    }

    List<BrushAssets.Material> brushPalette(String name, Limits rules) {
        List<BrushAssets.Material> entries = new ArrayList<>();
        if (!config.hasKey(BRUSH_PALETTES,name)) return entries;
        for (String line : config.get(BRUSH_PALETTES,name,new String[0]).getStringList()) {
            int split = line.lastIndexOf('@');
            if (split < 1) continue;
            IBlockState state = decode(line.substring(0,split));
            if (!rules.blocks.material(state)) continue;
            try { entries.add(new BrushAssets.Material(state,Integer.parseInt(line.substring(split+1)))); }
            catch (IllegalArgumentException malformed) { /* Other entries remain usable. */ }
        }
        return entries;
    }

    void save() {
        for (ToolSettings settings : tools.values()) {
            for (ToolParameter<?> p : settings.tool.parameters) {
                String value = settings.preferred(p);
                config.get("tools." + settings.tool.id, p.id, value).set(value);
            }
        }
        String[] entries = new String[recent.size()];
        for (int i = 0; i < entries.length; i++) {
            IBlockState state = recent.get(i);
            Block block = state.getBlock();
            entries[i] = block.getRegistryName() + "#" + block.getMetaFromState(state);
        }
        config.get("palette", "recent", new String[0]).set(entries);
        config.get("camera", "speed", 2).set(speed);
        if (config.hasChanged()) config.save();
    }

    private static IBlockState decode(String entry) {
        int split = entry.lastIndexOf('#');
        if (split <= 0) return null;
        try {
            ResourceLocation id = new ResourceLocation(entry.substring(0, split));
            int meta = Integer.parseInt(entry.substring(split + 1));
            if (meta < 0 || meta > 15 || !Block.REGISTRY.containsKey(id)) return null;
            return Block.REGISTRY.getObject(id).getStateFromMeta(meta);
        } catch (IllegalArgumentException | IndexOutOfBoundsException malformed) {
            return null;
        }
    }
}
