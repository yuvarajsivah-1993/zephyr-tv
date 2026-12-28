package com.gathin.tvhome;

import org.junit.Test;
import static org.junit.Assert.*;

public class BootSelectionTest {
    private final BootSelection dock = new BootSelection(new String[]{"a", "b", "c"});

    @Test public void movementClampsAndRetainsFocus() {
        dock.move(-1);
        assertEquals("a", dock.key());
        dock.move(1);
        dock.move(1);
        dock.move(1);
        assertEquals("c", dock.key());
        assertFalse(dock.consume("c", true));
    }

    @Test public void okLaunchesOnlyOnceAfterValidation() {
        dock.move(1);
        dock.confirm();
        assertTrue(dock.consume("b", true));
        assertFalse(dock.consume("b", true));
    }

    @Test public void removedOrReplacedAppNeverLaunches() {
        dock.confirm();
        assertFalse(dock.consume(null, true));
        dock.confirm();
        assertFalse(dock.consume("b", true));
    }

    @Test public void backOrMovingCancels() {
        dock.confirm();
        dock.cancel();
        assertFalse(dock.consume("a", true));
        dock.confirm();
        dock.move(1);
        assertFalse(dock.consume("b", true));
    }

    @Test public void backgroundHomeCannotLaunchLater() {
        dock.confirm();
        assertFalse(dock.consume("a", false));
        assertFalse(dock.consume("a", true));
    }
}
