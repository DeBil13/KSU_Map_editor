package dev.ksu.editor.tool;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** One tool's values. All mutation, including configuration and packet decoding, validates the declaration. */
public final class ToolSettings {
    public final Tool tool;
    public final Limits limits;
    private final Map<ToolParameter<?>, Object> overrides = new HashMap<>();
    private long revision;

    public ToolSettings(Tool tool) { this(tool, Limits.UNLIMITED); }
    public ToolSettings(Tool tool, Limits limits) { this.tool = tool; this.limits = limits; }

    public int maximum(ToolParameter.IntRange field) { return limits.maximum(tool, field); }

    public boolean accepts(ToolParameter.IntRange field, Integer value) {
        return field.accepts(value) && (value == null || value <= maximum(field));
    }

    public boolean allowedBy(Limits rules) {
        for (ToolParameter<?> p : tool.parameters) if (p instanceof ToolParameter.IntRange) {
            ToolParameter.IntRange field = (ToolParameter.IntRange) p;
            Integer value = get(field);
            if (value != null && value > rules.maximum(tool, field)) return false;
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    public <T> T get(ToolParameter<T> parameter) {
        if (!tool.parameters.contains(parameter)) throw new IllegalArgumentException(tool.id + "." + parameter.id);
        // Both interactive writes and saved preferences are checked against the typed declaration.
        Object value = overrides.getOrDefault(parameter, parameter.initial);
        if (value instanceof Integer && parameter instanceof ToolParameter.IntRange)
            value = Math.min((Integer) value, maximum((ToolParameter.IntRange) parameter));
        return (T) value;
    }

    public <T> boolean set(ToolParameter<T> parameter, T value) {
        T previous = get(parameter);
        if (!parameter.accepts(value) || (value instanceof Integer && parameter instanceof ToolParameter.IntRange
                && (Integer) value > maximum((ToolParameter.IntRange) parameter))) throw new IllegalArgumentException(parameter.id);
        if (Objects.equals(previous, value)) return false;
        if (Objects.equals(parameter.initial, value)) overrides.remove(parameter);
        else overrides.put(parameter, value);
        revision++;
        return true;
    }

    public void adjust(ToolParameter.IntRange parameter, int delta) {
        Integer current = get(parameter);
        set(parameter, current == null ? parameter.min : Math.min(maximum(parameter), parameter.clamp((long) current + delta)));
    }

    public long revision() { return revision; }

    public ToolParameter<?> missing() {
        for (ToolParameter<?> p : tool.parameters) if (p.visible(this) && get(p) == null) return p;
        return null;
    }

    public boolean ready() { return missing() == null; }

    public String format(ToolParameter<?> parameter) {
        Object value = get(parameter);
        return value == null ? "" : value.toString();
    }

    public <T> void parse(ToolParameter<T> parameter, String text) { set(parameter, parameter.parse(text)); }

    /** Preserve a preferred value across servers; get() applies this session's maximum. */
    public <T> void restore(ToolParameter<T> parameter, String text) {
        T raw = parameter.parse(text);
        if (!tool.parameters.contains(parameter) || !parameter.accepts(raw)) throw new IllegalArgumentException(parameter.id);
        Object previous = overrides.getOrDefault(parameter, parameter.initial);
        if (Objects.equals(parameter.initial, raw)) overrides.remove(parameter);
        else overrides.put(parameter, raw);
        if (!Objects.equals(previous, raw)) revision++;
    }

    public String preferred(ToolParameter<?> parameter) {
        Object raw = overrides.getOrDefault(parameter, parameter.initial);
        return raw == null ? "" : raw.toString();
    }

    public ToolSettings snapshot() {
        ToolSettings copy = new ToolSettings(tool, limits);
        copy.overrides.putAll(overrides);
        return copy;
    }
}
