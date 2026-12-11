package dev.ksu.editor.structure;

import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

/** A decoded snapshot awaiting user approval if any referenced states were unavailable. */
public final class SchematicImport {
    public final StructureData data;
    public final Map<String,Long> missing;

    public SchematicImport(StructureData data, Map<String,Long> missing) {
        this.data = data;
        this.missing = Collections.unmodifiableMap(new TreeMap<>(missing));
    }
}
