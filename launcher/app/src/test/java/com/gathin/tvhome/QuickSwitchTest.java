package com.gathin.tvhome;

import org.junit.Test;
import static org.junit.Assert.*;

public class QuickSwitchTest {
    @Test public void alternatesAndDeduplicates() {
        assertEquals("a,b,c,d,e", QuickSwitch.promote("b,a,c,d,e", "a"));
        assertEquals("a,b,c,d,e", QuickSwitch.promote("b,c,d,e,f", "a"));
        assertEquals("a", QuickSwitch.promote("", "a"));
    }
    @Test public void systemScreensExcluded() {
        assertFalse(QuickSwitch.eligible("com.android.tv.settings"));
        assertFalse(QuickSwitch.eligible(BuildConfig.APPLICATION_ID));
        assertTrue(QuickSwitch.eligible("org.example.player"));
    }
    @Test public void capturesFirstScreenAndConsumesOnlyOnePair() {
        QuickSwitch.Taps t = new QuickSwitch.Taps();
        assertFalse(t.tap(1, false));
        assertTrue(t.tap(291, true));
        assertFalse(t.fromHome);
        assertFalse(t.tap(301, true));
        assertFalse(t.tap(600, false));
        t.reset();
        assertFalse(t.tap(620, false));
    }
}
