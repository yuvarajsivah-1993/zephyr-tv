package com.gathin.tvhome;

import org.junit.Test;
import static org.junit.Assert.*;

public class MuteSequenceTest {
    @Test public void twoTransitionsRestoreOriginalMuteState() {
        for (boolean initial : new boolean[]{true, false}) {
            MuteSequence s = new MuteSequence(initial);
            assertFalse(s.changed(!initial, 20));
            assertTrue(s.changed(initial, 150));
            assertFalse(s.changed(initial, 151));
            assertFalse(s.changed(!initial, 170));
        }
    }
    @Test public void duplicatesAreNotTapsAndDoNotExtendWindow() {
        MuteSequence s = new MuteSequence(false);
        assertFalse(s.changed(false, 0));
        assertFalse(s.changed(true, 1));
        assertFalse(s.changed(true, 280));
        assertFalse(s.changed(false, 300));
        assertTrue(s.changed(true, 350));
    }
}
