package dev.ksu.editor.tool.brush;

import dev.ksu.editor.tool.ToolParameter;
import dev.ksu.editor.tool.Tool;
import dev.ksu.editor.tool.ToolSettings;
import static dev.ksu.editor.tool.ToolParameter.*;
import static dev.ksu.editor.tool.ToolParameters.*;

/** Operation and footprint are independent. These declarations drive the inspector and server limits. */
public final class BrushOptions {
    public static final Choice MODE = new Choice("brush_mode", "paint", "paint", "raise", "lower", "smooth",
            "level", "biome", "stamp", "scatter", "entities", "tree", "erase");
    public static final Choice LEVEL_MODE = new Choice("level_mode","layered","layered","instant") {
        @Override public boolean visible(ToolSettings s) { return mode(s,"level"); }
    };
    public static boolean instantLevel(ToolSettings s) {
        return mode(s,"level") && s.get(LEVEL_MODE).equals("instant");
    }

    public static final Choice DIRECTION = new Choice("terrain_direction","vertical","vertical","normal") {
        @Override public boolean visible(ToolSettings s) { return (mode(s,"raise") || mode(s,"lower")) && !thawing(s); }
    };
    public static final Choice LOWER_EFFECT = new Choice("lower_effect","remove","remove","thaw") {
        @Override public boolean visible(ToolSettings s) { return mode(s,"lower"); }
    };
    public static final Choice SMOOTH_EFFECT = new Choice("smooth_effect","average","average","basins","transport","drainage") {
        @Override public boolean visible(ToolSettings s) { return mode(s,"smooth"); }
    };
    public static boolean thawing(ToolSettings s) { return mode(s,"lower") && s.get(LOWER_EFFECT).equals("thaw"); }
    public static boolean alongFace(ToolSettings s) { return DIRECTION.visible(s) && s.get(DIRECTION).equals("normal"); }

    public static final Choice TREE = new Choice("tree_species","oak","oak","birch","spruce","jungle","acacia","dark_oak") {
        @Override public boolean visible(ToolSettings settings) { return mode(settings,"tree"); }
    };
    public static final IntRange TREE_SPREAD = new IntRange("tree_spread",0,0) {
        @Override public boolean visible(ToolSettings settings) { return mode(settings,"tree"); }
    };
    public static final Choice FORM = new Choice("brush_form", "circle", "circle", "square", "sphere", "cylinder", "cone", "cube");
    public static final IntRange STRENGTH = new IntRange("strength", 0, 100, 100);
    public static final IntRange SMOOTHING = new IntRange("smoothing", 1, 1) {
        @Override public boolean visible(ToolSettings settings) { return mode(settings, "smooth") && settings.get(SMOOTH_EFFECT).equals("average"); }
    };
    public static final IntRange FEATHER = new IntRange("feather", 0, 100, 0);
    public static final IntRange MIN_SLOPE = new IntRange("min_slope", 0, 90, 0);
    public static final IntRange MAX_SLOPE = new IntRange("max_slope", 0, 90, 90);
    public static final Choice MIRROR = new Choice("mirror_axes", "none", "none", "x", "z", "xz", "y", "xy", "yz", "xyz");
    public static final Choice ENTITY_GROUP = new Choice("entity_group", "mobs", "mobs", "items", "other", "all") {
        @Override public boolean visible(ToolSettings settings) { return mode(settings, "entities"); }
    };
    public static final IntRange SPACING = new IntRange("scatter_spacing", 1, 6) {
        @Override public boolean visible(ToolSettings settings) { return mode(settings, "scatter") || mode(settings, "tree"); }
    };
    public static final Toggle FACE_ANCHOR = new Toggle("paint_face_anchor", false) {
        @Override public boolean visible(ToolSettings settings) { return mode(settings, "paint"); }
    };
    public static final Toggle PAINT_ON_BLOCKS = new Toggle("paint_on_blocks", false) {
        @Override public boolean visible(ToolSettings settings) { return mode(settings, "paint"); }
    };
    public static final Toggle SELECTION_SCOPE = new Toggle("scatter_selection", false) {
        @Override public boolean visible(ToolSettings settings) { return mode(settings, "scatter"); }
    };
    public static final ToolParameter<?>[] OPTIONS = {MODE, DIRECTION, LOWER_EFFECT, SMOOTH_EFFECT, TREE, TREE_SPREAD, FACE_ANCHOR, PAINT_ON_BLOCKS, STRENGTH, FORM, STEP, SMOOTHING, LEVEL_MODE, HEIGHT_SOURCE, HEIGHT,
            FEATHER, MIN_SLOPE, MAX_SLOPE, MIRROR, ENTITY_GROUP, SPACING, SELECTION_SCOPE, INCLUDE_AIR, FILL_ONLY};

    public static Choice operation(Tool tool) { return tool == Tool.COAT ? CoatingBrush.MODE : tool == Tool.SCULPT ? SculptBrush.MODE : MODE; }
    public static Choice form(Tool tool) { return tool == Tool.SCULPT ? SculptBrush.FORM : FORM; }
    public static boolean mode(ToolSettings settings, String id) { return id.equals(settings.get(operation(settings.tool))); }
    public static boolean sculpts(ToolSettings settings) {
        if (settings.tool != Tool.BRUSH) return settings.tool == Tool.SCULPT;
        switch (settings.get(MODE)) {
            case "raise": case "lower": case "smooth": case "level": return true;
            default: return false;
        }
    }
    public static boolean usesPalette(ToolSettings s) { return s.tool == Tool.COAT || mode(s,"paint"); }
    public static boolean stamps(ToolSettings settings) { return mode(settings, "stamp") || mode(settings, "scatter"); }
    public static boolean filters(ToolParameter<?> p) {
        return p == FEATHER || p == MIN_SLOPE || p == MAX_SLOPE || p == MIRROR || p == FILL_ONLY;
    }
    private BrushOptions() {}
}
