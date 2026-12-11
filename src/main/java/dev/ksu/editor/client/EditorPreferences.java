package dev.ksu.editor.client;

import dev.ksu.editor.EditorLog;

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

/** Client-local preferences scoped by server or save directory, with registry names that survive ID remapping. */
final class EditorPreferences {
    static final int PALETTE_SIZE = 10;
    private static final double[] SPEEDS = {0.25, 0.5, 1, 2, 4, 8};
    private final Configuration config;
    final int heldIntervalMillis;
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
        this(scopedFile("client"), limits);
    }

    static File scopedFile(String section) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
        String key;
        if (mc.getIntegratedServer() != null) key = "world/"+mc.getIntegratedServer().getFolderName();
        else if (mc.getCurrentServerData() != null) key = "server/"+mc.getCurrentServerData().serverIP.toLowerCase(java.util.Locale.ROOT);
        else key = "server/"+mc.getConnection().getNetworkManager().getRemoteAddress();
        File configDir = Loader.instance().getConfigDir();
        String id = java.util.UUID.nameUUIDFromBytes(key.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        File target = new File(new File(configDir,"ksu-editor-profiles"),id+"-"+section+".cfg");
        File legacy = new File(configDir,"ksu-editor-"+section+".cfg");
        if (!target.exists() && legacy.isFile()) {
            try {
                java.nio.file.Files.createDirectories(target.getParentFile().toPath());
                java.nio.file.Files.copy(legacy.toPath(),target.toPath());
            } catch (java.io.IOException error) {
                EditorLog.warning("preferences","Could not migrate editor preferences",error);
            }
        }
        return target;
    }

    EditorPreferences(File file) { this(file, Limits.UNLIMITED); }

    EditorPreferences(File file, Limits limits) {
        config = new Configuration(file);
        config.load();
        heldIntervalMillis = config.getInt("heldIntervalMillis","brush",0,0,Integer.MAX_VALUE,
                "Delay between held brush strokes. Zero uses the accelerating repeat cadence.");
        migrateTerrainMode();
        for (Tool tool : Tool.values()) {
            ToolSettings settings = new ToolSettings(tool, limits);
            tools.put(tool, settings);
            for (ToolParameter<?> p : tool.parameters) {
                String fallback = settings.preferred(p);
                String legacy = p == ToolParameters.HEIGHT || p == ToolParameters.HEIGHT_SOURCE ? "tools.level" : "tools.raise";
                if (tool == Tool.BRUSH && config.hasKey(legacy,p.id)) fallback = config.get(legacy,p.id,fallback).getString();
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

    private void migrateTerrainMode() {
        String category = "tools.brush";
        if (!config.hasKey(category,"brush_mode")) return;
        net.minecraftforge.common.config.Property mode = config.get(category,"brush_mode","paint");
        String next, key, value;
        switch (mode.getString()) {
            case "extrude": next = "raise"; key = "terrain_direction"; value = "normal"; break;
            case "inset": next = "lower"; key = "terrain_direction"; value = "normal"; break;
            case "melt": next = "lower"; key = "lower_effect"; value = "thaw"; break;
            case "slide": next = "smooth"; key = "smooth_effect"; value = "transport"; break;
            case "erode": next = "smooth"; key = "smooth_effect"; value = "drainage"; break;
            case "deposit": next = "smooth"; key = "smooth_effect"; value = "basins"; break;
            default: return;
        }
        config.get(category,key,value).set(value);
        mode.set(next);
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

    void restoreWorkspace(EditorModel model) {
        String active = config.getString("tool","workspace",model.tool.id,"");
        for (Tool candidate : Tool.values()) if (candidate.id.equals(active)) model.tool = candidate;
        IBlockState chosen = decode(config.getString("material","workspace","",""));
        if (model.limits.blocks.material(chosen)) model.material = chosen;
        try { model.mask = dev.ksu.editor.tool.Mask.valueOf(config.getString("mask","workspace","OFF","")); }
        catch (IllegalArgumentException unknown) { model.mask = dev.ksu.editor.tool.Mask.OFF; }
        java.util.Set<Integer> samples = new java.util.LinkedHashSet<>();
        for (String name : config.get("workspace","samples",new String[0]).getStringList()) {
            if (name.endsWith("#*")) {
                try {
                    ResourceLocation id = new ResourceLocation(name.substring(0,name.length()-2));
                    if (Block.REGISTRY.containsKey(id)) samples.add(Block.getIdFromBlock(Block.REGISTRY.getObject(id)));
                } catch (IllegalArgumentException unknown) { /* Missing mod or renamed block. */ }
            } else {
                IBlockState state = decode(name);
                if (state != null) samples.add(dev.ksu.editor.tool.Mask.sample(state));
            }
        }
        model.maskBlocks = Collections.unmodifiableSet(samples);
        model.brush.usePalette(readPalette(config.get("workspace","materials",new String[0]).getStringList(),model.limits));
        net.minecraft.world.biome.Biome biome = net.minecraft.world.biome.Biome.getBiome(model.brush.biome);
        String biomeName = config.getString("biome","workspace",biome.getRegistryName().toString(),"");
        try {
            ResourceLocation id = new ResourceLocation(biomeName);
            if (net.minecraft.world.biome.Biome.REGISTRY.containsKey(id)) model.brush.biome =
                    net.minecraft.world.biome.Biome.getIdForBiome(net.minecraft.world.biome.Biome.REGISTRY.getObject(id));
        } catch (IllegalArgumentException unknown) { /* Use the default biome. */ }
    }

    void saveWorkspace(EditorModel model) {
        config.get("workspace","tool",model.tool.id).set(model.tool.id);
        config.get("workspace","material","").set(model.material == null ? "" : encode(model.material));
        config.get("workspace","mask","OFF").set(model.mask.name());
        List<String> names = new ArrayList<>();
        for (int sample : model.maskBlocks) {
            IBlockState state = dev.ksu.editor.tool.Mask.state(sample);
            names.add(sample < 0 || sample == 0 ? encode(state) : state.getBlock().getRegistryName()+"#*");
        }
        config.get("workspace","samples",new String[0]).set(names.toArray(new String[0]));
        config.get("workspace","materials",new String[0]).set(writePalette(model.brush.assets.materials));
        net.minecraft.world.biome.Biome biome = net.minecraft.world.biome.Biome.getBiome(model.brush.biome);
        if (biome != null) config.get("workspace","biome","").set(biome.getRegistryName().toString());
        save();
    }

    private static String encode(IBlockState state) {
        Block block = state.getBlock();
        return block.getRegistryName()+"#"+block.getMetaFromState(state);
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
        config.get(BRUSH_PALETTES,name,new String[0]).set(writePalette(materials));
        config.save();
        return true;
    }

    private static String[] writePalette(List<BrushAssets.Material> materials) {
        String[] values = new String[materials.size()];
        for (int i=0; i<values.length; i++) {
            BrushAssets.Material m = materials.get(i);
            values[i] = encode(m.state)+"@"+m.weight;
        }
        return values;
    }

    List<BrushAssets.Material> brushPalette(String name, Limits rules) {
        if (!config.hasKey(BRUSH_PALETTES,name)) return Collections.emptyList();
        return readPalette(config.get(BRUSH_PALETTES,name,new String[0]).getStringList(),rules);
    }

    private static List<BrushAssets.Material> readPalette(String[] lines,Limits rules) {
        List<BrushAssets.Material> entries = new ArrayList<>();
        for (String line : lines) {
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
