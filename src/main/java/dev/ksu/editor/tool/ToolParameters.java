package dev.ksu.editor.tool;

import dev.ksu.editor.tool.ToolParameter.*;
import net.minecraft.util.math.BlockPos;
import dev.ksu.editor.tool.brush.BrushOptions;

/** Reusable declarations. Tool specifies which ones belong to each instrument. */
public final class ToolParameters {
    public static final IntRange RADIUS = new IntRange("radius", 0, 3);
    public static final IntRange STEP = new IntRange("step", 1, 1) {
        @Override public boolean visible(ToolSettings s) {
            String mode = s.get(BrushOptions.MODE);
            return !(BrushOptions.instantLevel(s) || mode.equals("paint") || mode.equals("entities") || mode.equals("stamp") || mode.equals("scatter")
                    || mode.equals("erase") || mode.equals("tree") || mode.equals("biome") || BrushOptions.thawing(s) || mode.equals("smooth") && s.get(BrushOptions.SMOOTH_EFFECT).equals("transport"));
        }
    };
    public static final IntRange DIAMETER = new IntRange("diameter", 1, 1);
    public static final Toggle FILL_ONLY = new Toggle("fill_only", false) {
        @Override public boolean visible(ToolSettings settings) {
            return !settings.tool.brush || !(BrushOptions.mode(settings,"erase") || BrushOptions.mode(settings,"carve"));
        }
    };
    public static final Choice FILL_SOURCE = new Choice("fill_source","block","block","palette","air");
    public static final Toggle INCLUDE_AIR = new Toggle("include_air", false) {
        @Override public boolean visible(ToolSettings settings) {
            return settings.tool == Tool.SELECT || BrushOptions.stamps(settings);
        }
    };
    public static final Toggle ADJACENT = new Toggle("adjacent", true);

    public static final String FIXED = "fixed", CURSOR = "cursor";
    public static final Choice HEIGHT_SOURCE = new Choice("height_source", FIXED, FIXED, CURSOR) {
        @Override public boolean visible(ToolSettings s) { return BrushOptions.mode(s,"level"); }
    };
    public static final IntRange HEIGHT = new IntRange("height", 0, 255, null) {
        @Override public boolean visible(ToolSettings settings) { return HEIGHT_SOURCE.visible(settings) && FIXED.equals(settings.get(HEIGHT_SOURCE)); }
        @Override public Integer suggested(BlockPos eye) { return clamp(eye.getY()); }
    };

    private ToolParameters() {}
}
