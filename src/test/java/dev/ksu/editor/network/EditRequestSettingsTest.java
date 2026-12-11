package dev.ksu.editor.network;

import dev.ksu.editor.tool.Mask;
import dev.ksu.editor.tool.ToolParameter;
import dev.ksu.editor.tool.brush.BrushDab;
import java.util.*;
import dev.ksu.editor.tool.Tool;
import dev.ksu.editor.tool.ToolSettings;
import io.netty.buffer.Unpooled;
import net.minecraft.network.PacketBuffer;
import org.junit.Test;
import static dev.ksu.editor.tool.ToolParameters.*;
import static org.junit.Assert.*;

public class EditRequestSettingsTest {
    @Test public void synchronizesParametersByIdRegardlessOfRowOrder() {
        ToolSettings raise = brush("brush_mode", "raise", "step", "6", "radius", "8");
        assertEquals(Integer.valueOf(8), raise.get(RADIUS));
        assertEquals(Integer.valueOf(6), raise.get(STEP));
        assertTrue(decode(Tool.SELECT).ready());
        ToolSettings level = brush("brush_mode", "level", "height", "", "height_source", CURSOR, "radius", "3");
        assertTrue(level.ready());
        assertNull(level.get(HEIGHT));
    }

    @Test public void onlyDiscreteBrushPressesBypassTheServerIntervalAfterDecoding() {
        for (Tool tool : new Tool[]{Tool.BRUSH,Tool.COAT,Tool.SCULPT}) for (boolean repeat : new boolean[]{false,true}) {
            EditRequest request = new EditRequest(EditRequest.Action.APPLY,42);
            request.a = request.b = net.minecraft.util.math.BlockPos.ORIGIN;
            request.settings = new ToolSettings(tool);
            request.dab = new BrushDab();
            request.dab.heldRepeat = repeat;
            PacketBuffer buf = new PacketBuffer(Unpooled.buffer());
            try {
                request.toBytes(buf);
                EditRequest copy = new EditRequest();
                copy.fromBytes(buf);
                assertEquals(!repeat,copy.isBrushPress());
                copy.action = EditRequest.Action.UNDO;
                assertFalse(copy.isBrushPress());
            } finally { buf.release(); }
        }
    }

    @Test public void serverRejectsInvalidIncompleteAndForeignParameters() {
        assertNull(brush("brush_mode", "level", "radius", "3", "height_source", FIXED, "height", ""));
        assertNull(brush("brush_mode", "level", "radius", "3", "height_source", FIXED, "height", "256"));
        assertNull(brush("brush_mode", "level", "radius", "3", "height_source", "typo", "height", "0"));
        assertNull(decode(Tool.BRUSH, "radius", "1"));
        assertNull(brush("radius", "1", "radius", "2"));
        assertNull(brush("radius", "8", "diameter", "1"));
        assertNull(brush("radius", "-1", "step", "1"));
        assertNull(decode(Tool.LINE, "diameter", "2", "adjacent", "bad"));
    }

    // Supply current defaults around overrides. Duplicate and foreign IDs remain on the wire.
    private static ToolSettings brush(String... overrides) {
        ToolSettings defaults = new ToolSettings(Tool.BRUSH);
        List<String> tokens = new ArrayList<>(Arrays.asList(overrides));
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < overrides.length; i += 2) ids.add(overrides[i]);
        for (ToolParameter<?> p : Tool.BRUSH.parameters) {
            if (!ids.contains(p.id)) {
                tokens.add(p.id);
                tokens.add(defaults.format(p));
            }
        }
        return decode(Tool.BRUSH,tokens.toArray(new String[0]));
    }

    private static ToolSettings decode(Tool tool, String... pairs) {
        PacketBuffer buf = new PacketBuffer(Unpooled.buffer());
        try {
            buf.writeByte(EditRequest.Action.APPLY.ordinal()).writeLong(123);
            buf.writeByte(tool.ordinal()).writeLong(0).writeLong(0).writeInt(0).writeByte(Mask.OFF.ordinal()).writeInt(0);
            if (tool == Tool.BRUSH) new BrushDab().write(buf);
            buf.writeVarInt(pairs.length / 2);
            for (String token : pairs) buf.writeString(token);
            EditRequest result = new EditRequest();
            result.fromBytes(buf);
            return result.settings;
        } finally { buf.release(); }
    }
}
