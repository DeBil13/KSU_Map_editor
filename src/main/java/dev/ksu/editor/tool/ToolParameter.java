package dev.ksu.editor.tool;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.HashSet;
import net.minecraft.util.math.BlockPos;

/** A setting declaration shared by the inspector, preferences and server. Values live in ToolSettings. */
public abstract class ToolParameter<T> {
    public static final int MAX_TOKEN_LENGTH = 64;
    public final String id;
    public final T initial;

    protected ToolParameter(String id, T initial) {
        if (id.isEmpty() || id.length() > MAX_TOKEN_LENGTH) throw new IllegalArgumentException(id);
        this.id = id;
        this.initial = initial;
    }

    public final String key() { return "ksu.param." + id; }

    /** May depend on other settings of the same tool. Hidden values are retained. */
    public boolean visible(ToolSettings settings) { return true; }
    abstract boolean accepts(T value);
    abstract T parse(String value);

    public static class IntRange extends ToolParameter<Integer> {
        public final int min, max;

        public IntRange(String id, int min, Integer initial) { this(id, min, Integer.MAX_VALUE, initial); }

        public IntRange(String id, int min, int max, Integer initial) {
            super(id, initial);
            this.min = min;
            this.max = max;
            if (min > max || !accepts(initial)) throw new IllegalArgumentException(id);
        }

        public boolean accepts(Integer value) {
            return value == null ? initial == null : value >= min && value <= max;
        }

        @Override Integer parse(String value) {
            return value.isEmpty() ? null : Integer.valueOf(value);
        }

        public int clamp(long value) { return (int) Math.max(min, Math.min(max, value)); }

        /** Initial text for manual entry when this optional value has not been set. */
        public Integer suggested(BlockPos eye) { return initial; }
    }

    public static class Toggle extends ToolParameter<Boolean> {
        public Toggle(String id, boolean initial) { super(id, initial); }
        @Override boolean accepts(Boolean value) { return value != null; }

        @Override Boolean parse(String value) {
            if ("true".equals(value)) return true;
            if ("false".equals(value)) return false;
            throw new IllegalArgumentException(id);
        }
    }

    public static class Choice extends ToolParameter<String> {
        public final List<String> choices;

        public Choice(String id, String initial, String... choices) {
            super(id, initial);
            this.choices = Collections.unmodifiableList(Arrays.asList(choices.clone()));
            if (!accepts(initial) || new HashSet<>(this.choices).size() != choices.length) throw new IllegalArgumentException(id);
            for (String choice : choices)
                if (choice.isEmpty() || choice.length() > MAX_TOKEN_LENGTH) throw new IllegalArgumentException(choice);
        }

        @Override boolean accepts(String value) { return value != null && choices.contains(value); }
        @Override String parse(String value) { return value; }
        public String next(String value) { return choices.get((choices.indexOf(value) + 1) % choices.size()); }
    }
}
