package dev.ksu.editor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class EditorLogTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @Test public void unavailableLogDirectoryDoesNotPreventStartingOrEditing() throws Exception {
        Path root = temp.newFolder().toPath();
        Files.createFile(root.resolve("logs"));
        EditorLog.configure(Files.createDirectory(root.resolve("config")));
        EditorLog.warning("execution","access denied",null);
        EditorLog.critical("history","rollback",new IOException("test"));
        assertTrue(Files.isRegularFile(root.resolve("logs")));
    }

    @Test public void eachThresholdWritesOnlyItsLevelsToTheEditorDirectory() throws Exception {
        for (EditorLog.Severity threshold : EditorLog.Severity.values()) {
            Path path = temp.newFolder().toPath().resolve("logs/KSUEditor");
            try (EditorLog log = new EditorLog(path,threshold)) {
                for (EditorLog.Severity severity : EditorLog.Severity.values())
                    log.record(severity,"brush","test message",null);
            }
            String content = new String(Files.readAllBytes(path.resolve("editor-0.log")),StandardCharsets.UTF_8);
            for (EditorLog.Severity severity : EditorLog.Severity.values())
                assertEquals(threshold.ordinal() >= severity.ordinal(),content.contains("Z ["+severity+"] [brush] test message"));
        }
    }
}
