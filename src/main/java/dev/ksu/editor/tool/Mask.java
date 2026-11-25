package dev.ksu.editor.tool;

/** Terrain compares the original surface block. A line compares each destination block. */
public enum Mask {
    OFF, ONLY, EXCEPT;

    public boolean accepts(int candidate, java.util.Set<Integer> samples) {
        return this == OFF || samples.contains(candidate) == (this == ONLY);
    }

    public Mask next() { return values()[(ordinal() + 1) % values().length]; }
}
