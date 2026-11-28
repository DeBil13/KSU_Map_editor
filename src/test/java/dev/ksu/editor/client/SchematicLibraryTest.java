package dev.ksu.editor.client;

import dev.ksu.editor.structure.*;
import java.nio.file.Path;
import java.util.Collections;
import net.minecraft.init.Bootstrap;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class SchematicLibraryTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void usesOnlyLocalSchematicFilesAndPreservesAnExistingExport() throws Exception {
        Bootstrap.register();
        Path root = temporary.getRoot().toPath();
        SchematicLibrary library = new SchematicLibrary(root);
        StructureData data = new StructureData(1, 1, 1, new char[]{16});
        String file = library.save("Мост", data);
        assertEquals(Collections.singletonList("Мост.schematic"), library.list());
        assertTrue(data.sameBlocks(library.load(file, false).data));
        try { library.save(file, new StructureData(1, 1, 1, new char[]{0})); fail(); }
        catch (SchematicIO.Problem ex) { assertEquals("exists", ex.key); }
        assertTrue(data.sameBlocks(library.load(file, false).data));
        try { library.save("../test", data); fail(); }
        catch (SchematicIO.Problem ex) { assertEquals("name", ex.key); }
    }
}
