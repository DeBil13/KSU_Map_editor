package dev.ksu.editor.client;

import org.junit.Test;
import static org.junit.Assert.*;

public class TerrainBrushRepeatTest {
    @Test public void aNewPressWaitsOverASecondThenAcceleratesToFourTicks() {
        TerrainBrushRepeat repeat = new TerrainBrushRepeat(0);
        repeat.start(100);
        repeat.accepted(); // Acknowledgement for the initial click.
        long tick = 100;
        for (int gap : new int[]{24, 16, 12, 8, 6, 4, 4}) {
            tick += gap;
            assertFalse(repeat.due(tick - 1));
            assertTrue(repeat.due(tick));
            repeat.sent(tick);
            assertFalse(repeat.due(tick + 100));
            repeat.accepted();
        }
        repeat.stop();
        repeat.accepted();
        repeat.busy(tick);
        assertFalse(repeat.due(tick + 100));
        repeat.start(tick);
        assertFalse(repeat.due(tick + 23));
        assertTrue(repeat.due(tick + 24));
    }

    @Test public void retriesKeepTheirStageAndTheServerCanRequireLongerIntervals() {
        TerrainBrushRepeat repeat = new TerrainBrushRepeat(18);
        repeat.start(0);
        repeat.sent(24);
        repeat.busy(26);
        assertFalse(repeat.due(49));
        assertTrue(repeat.due(50));
        repeat.sent(50);
        repeat.accepted();
        assertFalse(repeat.due(67));
        assertTrue(repeat.due(68));
        repeat.sent(140); // Cursor reached terrain again after a long gap.
        repeat.accepted();
        assertFalse(repeat.due(157));
        assertTrue(repeat.due(158));
    }
}
