package dev.ksu.editor.network;

import dev.ksu.editor.tool.Mask;
import dev.ksu.editor.tool.Tool;
import dev.ksu.editor.tool.ToolSettings;
import io.netty.buffer.Unpooled;
import net.minecraft.network.PacketBuffer;
import org.junit.Test;
import static dev.ksu.editor.tool.ToolParameters.*;
import static org.junit.Assert.*;

public class EditRequestSettingsTest {
    @Test public void synchronizesParametersByIdRegardlessOfRowOrder() {
        ToolSettings raise = decode(Tool.RAISE, "step", "6", "radius", "8");
        assertEquals(Integer.valueOf(8), raise.get(RADIUS));
        assertEquals(Integer.valueOf(6), raise.get(STEP));
        assertTrue(decode(Tool.SELECT).ready());
        ToolSettings level = decode(Tool.LEVEL, "height", "", "height_source", CURSOR, "radius", "3");
        assertTrue(level.ready());
        assertNull(level.get(HEIGHT));
    }

    @Test public void serverRejectsInvalidIncompleteAndForeignParameters() {
        assertNull(decode(Tool.LEVEL, "radius", "3", "height_source", FIXED, "height", ""));
        assertNull(decode(Tool.LEVEL, "radius", "3", "height_source", FIXED, "height", "256"));
        assertNull(decode(Tool.LEVEL, "radius", "3", "height_source", "typo", "height", "0"));
        assertNull(decode(Tool.RAISE, "radius", "1"));
        assertNull(decode(Tool.RAISE, "radius", "1", "radius", "2"));
        assertNull(decode(Tool.RAISE, "radius", "8", "diameter", "1"));
        assertNull(decode(Tool.RAISE, "radius", "-1", "step", "1"));
        assertNull(decode(Tool.LINE, "diameter", "2", "adjacent", "bad"));
    }

    private static ToolSettings decode(Tool tool, String... pairs) {
        PacketBuffer buf = new PacketBuffer(Unpooled.buffer());
        try {
            buf.writeByte(EditRequest.Action.APPLY.ordinal()).writeLong(123);
            buf.writeByte(tool.ordinal()).writeLong(0).writeLong(0).writeInt(0).writeByte(Mask.OFF.ordinal()).writeInt(0);
            buf.writeVarInt(pairs.length / 2);
            for (String token : pairs) buf.writeString(token);
            EditRequest result = new EditRequest();
            result.fromBytes(buf);
            return result.settings;
        } finally { buf.release(); }
    }
}
