package dev.ksu.editor.tool;

import io.netty.buffer.ByteBuf;
import java.util.*;

/** Immutable server policy. Zero means the operator has not imposed an upper bound. */
public final class Limits {
    public static final String REACH = "editor.editRadius", PICK = "editor.pickDistance", BLOCKS = "edit.maxBlocks",
            HISTORY = "edit.historySteps", COOLDOWN = "edit.cooldownTicks", LINE = "line.maxLength",
            SEARCH = "terrain.surfaceSearch", LEVEL_STEP = "level.maxChange", CENTERS = "pen.maxCenters", LINE_NODES = "line.maxNodes", PROFILE = "path.maxProfileVertices",
            VOLUME = "selection.maxVolume", FILE_BYTES = "schematic.maxBytes";
    public static final String BRUSH_WORK = "brush.maxSamples", ASSET_BYTES = "brush.maxResourceBytes",
            STAMP_XZ = "brush.maxHorizontalSpread", STAMP_Y = "brush.maxVerticalSpread";
    public static final Limits UNLIMITED = new Limits(Collections.emptyMap());
    private final Map<String, Long> values;

    public final BlockPolicy blocks;

    public Limits(Map<String, Long> configured) { this(configured, BlockPolicy.DEFAULT); }

    public Limits(Map<String, Long> configured, BlockPolicy blocks) {
        this.blocks = blocks;
        for (long value : configured.values())
            if (value < 0) throw new IllegalArgumentException("Expected a nonnegative limit");
        values = Collections.unmodifiableMap(new HashMap<>(configured));
    }

    public static String key(Tool tool, ToolParameter.IntRange field) {
        String prefix = tool.id + "_";
        String name = field.id.startsWith(prefix) ? field.id.substring(prefix.length()) : field.id;
        return "tools." + tool.id + "." + name;
    }

    public static List<String> keys() {
        List<String> keys = new ArrayList<>(Arrays.asList(REACH, PICK, BLOCKS, HISTORY, COOLDOWN, LINE, SEARCH,
                LEVEL_STEP, CENTERS, LINE_NODES, PROFILE, VOLUME, FILE_BYTES, BRUSH_WORK, ASSET_BYTES, STAMP_XZ, STAMP_Y));
        for (Tool tool : Tool.values()) for (ToolParameter<?> field : tool.parameters)
            if (field instanceof ToolParameter.IntRange) keys.add(key(tool, (ToolParameter.IntRange) field));
        return keys;
    }

    public long get(String key) { return values.getOrDefault(key, 0L); }
    public boolean exceeds(String key, long count) { return get(key) > 0 && count > get(key); }

    public int bound(String key, int naturalMaximum) {
        long limit = get(key);
        return limit == 0 ? naturalMaximum : (int) Math.min(limit, naturalMaximum);
    }

    public int maximum(Tool tool, ToolParameter.IntRange field) { return bound(key(tool, field), field.max); }

    public void write(ByteBuf buf) { for (String key : keys()) buf.writeLong(get(key)); blocks.write(buf); }

    public static Limits read(ByteBuf buf) {
        Map<String, Long> values = new HashMap<>();
        for (String key : keys()) values.put(key, buf.readLong());
        return new Limits(values, BlockPolicy.read(buf));
    }
}
