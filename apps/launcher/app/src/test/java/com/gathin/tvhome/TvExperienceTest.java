package com.gathin.tvhome;

import org.junit.Test;
import static org.junit.Assert.*;

public class TvExperienceTest {
    @Test public void remainingTimeUsesWholeMinutes() {
        assertEquals(0, TvExperience.minutesLeft(0, 1000));
        assertEquals(0, TvExperience.minutesLeft(3000, 2000));
        assertEquals(2, TvExperience.minutesLeft(2000, 62001));
        assertEquals(1, TvExperience.minutesLeft(2000, 62000));
    }
    @Test public void timerCrossesMidnight() {
        assertEquals(30, TvExperience.until(1425, 15));
        assertEquals(1440, TvExperience.until(10, 10));
        assertEquals(60, TvExperience.until(10, 70));
    }
    @Test public void noFakePercentages() {
        assertEquals(-1, TvExperience.battery(110));
        assertEquals(-1, TvExperience.battery(-100));
        assertEquals(0, TvExperience.battery(0));
        assertEquals(100, TvExperience.battery(100));
    }

    @Test public void menuPairNeedsTwoPressesWithinWindow() {
        assertFalse(TvExperience.menuPair(0, 200, true));
        assertFalse(TvExperience.menuPair(5, 356, true));
        assertTrue(TvExperience.menuPair(5, 355, true));
        assertFalse(TvExperience.menuPair(5, 100, false));
    }
    @Test public void sleepOptionsAndExtensions() {
        assertEquals(0, TvExperience.timerChoice(0, 15));
        assertEquals(45, TvExperience.timerChoice(3, 0));
        assertEquals(120, TvExperience.timerChoice(7, 0));
        assertEquals(43, TvExperience.timerChoice(7, 28));
        assertEquals(1, TvExperience.timerChoice(8, 0));
    }
}
