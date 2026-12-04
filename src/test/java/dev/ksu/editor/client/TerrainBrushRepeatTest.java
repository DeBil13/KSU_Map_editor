package dev.ksu.editor.client;

import org.junit.Test;
import static org.junit.Assert.*;

public class TerrainBrushRepeatTest {
    @Test public void heldBrushStartsSlowlyAndNeverRepeatsFasterThanFourDabsPerSecond() {
        TerrainBrushRepeat repeat = new TerrainBrushRepeat(0);
        repeat.start(100);
        repeat.accepted(); // Acknowledgement for the initial click.
        long millis = 100;
        for (int gap : new int[]{450, 350, 300, 250, 250}) {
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
        assertFalse(repeat.due(millis + 449));
        assertTrue(repeat.due(millis + 450));
    }

    @Test public void releasingAndClickingCannotBypassTheLastDab() {
        TerrainBrushRepeat repeat = new TerrainBrushRepeat(0);
        assertTrue(repeat.allowPress(100));
        repeat.start(100);
        repeat.stop();
        assertFalse(repeat.allowPress(200));
        assertFalse(repeat.due(449));
        assertTrue(repeat.due(450));
        repeat.sent(450);
        repeat.stop();
        assertFalse(repeat.allowPress(799));
        assertTrue(repeat.allowPress(800));
    }

    @Test public void retriesKeepTheirStageAndTheServerCanRequireLongerIntervals() {
        TerrainBrushRepeat repeat = new TerrainBrushRepeat(1);
        repeat.start(0);
        repeat.sent(450);
        repeat.busy(452);
        assertFalse(repeat.due(901));
        assertTrue(repeat.due(902));
        repeat.sent(902);
        repeat.accepted();
        assertFalse(repeat.due(1251));
        assertTrue(repeat.due(1252));

        TerrainBrushRepeat limited = new TerrainBrushRepeat(12);
        limited.start(1000);
        assertFalse(limited.due(1599));
        assertTrue(limited.due(1600));
        limited.sent(1600); // No catch-up burst after a late frame.
        limited.accepted();
        assertFalse(limited.due(2199));
        assertTrue(limited.due(2200));
    }
}
