package dev.ksu.editor.client;

import org.junit.Test;
import static org.junit.Assert.*;

public class TerrainBrushRepeatTest {
    @Test public void firstTwoGapsAreSeventyMillisThenTheBrushAccelerates() {
        TerrainBrushRepeat repeat = new TerrainBrushRepeat(0);
        repeat.start(100);
        repeat.accepted(); // Acknowledgement for the initial click.
        long millis = 100;
        for (int gap : new int[]{70, 70, 60, 50, 50}) {
            millis += gap;
            assertFalse(repeat.due(millis - 1));
            assertTrue(repeat.due(millis));
            repeat.sent(millis);
            assertFalse(repeat.due(millis + 100));
            repeat.accepted();
        }
        repeat.stop();
        repeat.accepted();
        repeat.busy(millis);
        assertFalse(repeat.due(millis + 100));
        repeat.start(millis);
        assertFalse(repeat.due(millis + 69));
        assertTrue(repeat.due(millis + 70));
    }

    @Test public void retriesKeepTheirStageAndTheServerCanRequireLongerIntervals() {
        TerrainBrushRepeat repeat = new TerrainBrushRepeat(1);
        repeat.start(0);
        repeat.sent(70);
        repeat.busy(72);
        assertFalse(repeat.due(141));
        assertTrue(repeat.due(142));
        repeat.sent(142);
        repeat.accepted();
        assertFalse(repeat.due(211));
        assertTrue(repeat.due(212));

        TerrainBrushRepeat limited = new TerrainBrushRepeat(2);
        limited.start(1000);
        assertFalse(limited.due(1099));
        assertTrue(limited.due(1100));
        limited.sent(1600); // No catch-up burst after a late frame.
        limited.accepted();
        assertFalse(limited.due(1699));
        assertTrue(limited.due(1700));
    }
}
