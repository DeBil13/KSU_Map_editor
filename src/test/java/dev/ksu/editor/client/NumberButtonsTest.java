package dev.ksu.editor.client;

import net.minecraft.client.gui.GuiTextField;
import org.junit.Test;
import static org.junit.Assert.*;

public class NumberButtonsTest {
    @Test public void inheritedValuesAndLimitsApplyBeforeCommittingTheText() {
        assertEquals(22, NumberButtons.adjust("", 12, 10, 0, 25));
        assertEquals(2, NumberButtons.adjust("", 12, -10, 0, 25));
        assertEquals(0, NumberButtons.adjust("4", 12, -10, 0, 25));
        assertEquals(25, NumberButtons.adjust("24", 12, 10, 0, 25));
        assertEquals(Integer.MAX_VALUE, NumberButtons.adjust("2147483647", 0, 10, 1, Integer.MAX_VALUE));
        assertThrows(NumberFormatException.class, () -> NumberButtons.adjust("-", 0, 1, -30, 30));
    }

    @Test public void clicksOnlyHitTheButtonsBelongingToTheirField() {
        GuiTextField first = new GuiTextField(0, null, 34, 36, 55, 13);
        GuiTextField next = new GuiTextField(1, null, 119, 36, 55, 13);
        assertEquals(-1, NumberButtons.direction(first, 21, 40));
        assertEquals(1, NumberButtons.direction(first, 95, 40));
        assertEquals(0, NumberButtons.direction(next, 95, 40));
        assertEquals(-1, NumberButtons.direction(next, 106, 40));
        assertEquals(0, NumberButtons.direction(first, 106, 40));
        assertEquals(0, NumberButtons.direction(first, 54, 40));
        assertEquals(0, NumberButtons.direction(first, 95, 50));
    }
}
