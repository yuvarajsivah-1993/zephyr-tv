package com.gathin.tvhome;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class LastOpenedTest {
    @Test public void sameBootKeepsTimestampAcrossStandbyAndRelaunch() {
        assertEquals(900L, LastOpened.recentTime(900L, 42, 42));
    }

    @Test public void restartHidesEvenFutureTimestamps() {
        assertEquals(0L, LastOpened.recentTime(Long.MAX_VALUE, 42, 43));
    }

    @Test public void oldEntriesWithoutBootMarkerAreHidden() {
        assertEquals(0L, LastOpened.recentTime(900L, Long.MIN_VALUE, 0));
    }

    @Test public void missingBootCounterUsesProcessScope() {
        assertEquals(900L, LastOpened.recentTime(900L, -10, -10));
        assertEquals(0L, LastOpened.recentTime(900L, -10, -20));
    }
}
