package dev.ksu.editor.tool;

public enum Tool {
    SELECT("select", true, false),
    RAISE("raise", false, true),
    LOWER("lower", false, true),
    LEVEL("level", false, true),
    LINE("line", true, false);

    public final String id;
    public final boolean twoPoints;
    public final boolean brush;

    Tool(String id, boolean twoPoints, boolean brush) {
        this.id = id;
        this.twoPoints = twoPoints;
        this.brush = brush;
    }

    public String key() { return "ksu.tool." + id; }
}
