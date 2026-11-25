package dev.ksu.editor.tool;

import java.util.Arrays;
import dev.ksu.editor.tool.shape.BrushShape;
import org.junit.Test;
import static dev.ksu.editor.tool.ToolParameters.*;
import static org.junit.Assert.*;

public class ToolSettingsTest {
    @Test public void sharedDeclarationsHaveIndependentValuesAndBoundedSteps() {
        ToolSettings raise = new ToolSettings(Tool.RAISE), lower = new ToolSettings(Tool.LOWER);
        assertEquals(Arrays.asList(RADIUS, STEP, BrushShape.PARAMETER, FILL_ONLY), raise.tool.parameters);
        raise.adjust(raise.tool.wheel, Integer.MAX_VALUE);
        lower.set(STEP, 4);
        assertEquals(Integer.valueOf(RADIUS.max), raise.get(RADIUS));
        assertEquals(Integer.valueOf(3), lower.get(RADIUS));
        assertEquals(Integer.valueOf(1), raise.get(STEP));
        long revision = raise.revision();
        raise.adjust(RADIUS, 1);
        assertEquals(revision, raise.revision());
        ToolSettings sent = raise.snapshot();
        raise.adjust(RADIUS, -1);
        assertEquals(Integer.valueOf(RADIUS.max), sent.get(RADIUS));
    }

    @Test public void dependentHeightReactsImmediatelyAndRetainsItsValueWhenHidden() {
        ToolSettings level = new ToolSettings(Tool.LEVEL);
        assertTrue(HEIGHT.visible(level));
        assertFalse(level.ready());
        level.set(HEIGHT_SOURCE, CURSOR);
        assertFalse(HEIGHT.visible(level));
        assertTrue(level.ready());
        level.set(HEIGHT_SOURCE, FIXED);
        assertFalse(level.ready());
        level.set(HEIGHT, 0);
        level.set(HEIGHT_SOURCE, CURSOR);
        level.set(HEIGHT_SOURCE, FIXED);
        assertTrue(level.ready());
        assertEquals(Integer.valueOf(0), level.get(HEIGHT));
    }

    @Test public void staleOrInvalidInputsCannotMutateSettings() {
        Limits rules = new Limits(java.util.Collections.singletonMap("tools.line.diameter", 24L));
        ToolSettings settings = new ToolSettings(Tool.LINE, rules);
        settings.parse(ADJACENT, "false");
        assertFalse(settings.get(ADJACENT));
        assertThrows(IllegalArgumentException.class, () -> settings.parse(ADJACENT, "bad"));
        assertThrows(IllegalArgumentException.class, () -> settings.parse(DIAMETER, "999"));
        assertThrows(IllegalArgumentException.class, () -> settings.set(RADIUS, 1));
        assertEquals(Integer.valueOf(1), settings.get(DIAMETER));
        assertFalse(settings.get(ADJACENT));
    }
}
