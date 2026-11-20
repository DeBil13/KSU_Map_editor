package dev.ksu.editor.server;

import dev.ksu.editor.network.EditorReply;
import dev.ksu.editor.tool.*;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.io.File;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import static dev.ksu.editor.tool.ToolParameters.*;

public class ServerLimitsTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    @Test public void firstStartInstallsTheCompleteTemplateAndEveryToolIsUnlimited() throws Exception {
        File legacy = new File(temp.getRoot(), "ksueditor.cfg");
        ServerRules.load(legacy);
        Path config = temp.getRoot().toPath().resolve(ServerRules.FILE);
        Properties installed = new Properties();
        try (Reader in = Files.newBufferedReader(config, StandardCharsets.UTF_8)) { installed.load(in); }
        assertEquals(new HashSet<>(Limits.keys()), installed.stringPropertyNames());
        for (String key : Limits.keys()) assertEquals(0, ServerRules.current().get(key));
        assertEquals(255, ServerRules.current().maximum(Tool.LEVEL, HEIGHT));
        Files.write(config, Arrays.asList("tools.raise.radius=15","tools.lower.radius=3","line.maxLength=5000000000",
                "edit.historySteps=1024","editor.editRadius=123456789"), StandardCharsets.UTF_8);
        ServerRules.load(legacy);
        Limits saved = ServerRules.current();
        assertEquals(15, saved.maximum(Tool.RAISE, RADIUS));
        assertEquals(3, saved.maximum(Tool.LOWER, RADIUS));
        assertEquals(5000000000L, saved.get(Limits.LINE));
        assertEquals(0, saved.get(Limits.BLOCKS));
        EditorReply opened = new EditorReply(EditorReply.Result.OPENED, 42, 0);
        opened.limits = saved;
        opened.undo = 999;
        opened.redo = 512;
        ByteBuf buf = Unpooled.buffer();
        try {
            opened.toBytes(buf);
            EditorReply received = new EditorReply();
            received.fromBytes(buf);
            for (String key : Limits.keys()) assertEquals(saved.get(key), received.limits.get(key));
            assertEquals(999, received.undo);
            assertEquals(512, received.redo);
        } finally { buf.release(); }
        Files.write(config, Collections.singletonList("edit.maxBlocks=-1"), StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class, () -> ServerRules.load(legacy));
        assertSame(saved, ServerRules.current());
        Files.write(config, new byte[0]);
        ServerRules.load(legacy);
    }
}
