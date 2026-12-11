package dev.ksu.editor.structure;

public enum StructureAction {
    COPY, CUT, PASTE, TRANSFORM, DELETE, IMPORT, EXPORT, CONFIRM, CANCEL;

    public boolean usesSource() { return this == CUT || this == TRANSFORM || this == DELETE; }
}
