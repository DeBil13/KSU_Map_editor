package dev.ksu.editor.tool;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** One tool's values. All mutation, including configuration and packet decoding, validates the declaration. */
public final class ToolSettings {
    public final Tool tool;
    private final Map<ToolParameter<?>, Object> overrides = new HashMap<>();
    private long revision;

    public ToolSettings(Tool tool) { this.tool = tool; }

    @SuppressWarnings("unchecked")
    public <T> T get(ToolParameter<T> parameter) {
        if (!tool.parameters.contains(parameter)) throw new IllegalArgumentException(tool.id + "." + parameter.id);
        // set() is the only writer and enforces the type associated with this key.
        return (T) overrides.getOrDefault(parameter, parameter.initial);
    }

    public <T> boolean set(ToolParameter<T> parameter, T value) {
        T previous = get(parameter);
        if (!parameter.accepts(value)) throw new IllegalArgumentException(parameter.id);
        if (Objects.equals(previous, value)) return false;
        if (Objects.equals(parameter.initial, value)) overrides.remove(parameter);
        else overrides.put(parameter, value);
        revision++;
        return true;
    }

    public void adjust(ToolParameter.IntRange parameter, int delta) {
        Integer current = get(parameter);
        set(parameter, current == null ? parameter.min : parameter.clamp((long) current + delta));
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

    public ToolSettings snapshot() {
        ToolSettings copy = new ToolSettings(tool);
        copy.overrides.putAll(overrides);
        return copy;
    }
}
