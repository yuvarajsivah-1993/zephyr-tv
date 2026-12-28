package com.gathin.tvhome;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlaybackSleepTest {
    @Test public void neverSleepsFromIdleOrAShortSound() {
        PlaybackSleep s = new PlaybackSleep();
        assertEquals(0, s.update(false, 0));
        assertEquals(0, s.update(true, 50));
        assertEquals(0, s.update(false, 30049));
        assertEquals(0, s.update(false, 600000));
    }

    @Test public void continuousMediaThenFiveMinutesWithoutPlayback() {
        PlaybackSleep s = new PlaybackSleep();
        s.update(true, 100);
        s.update(true, 5000);
        assertEquals(330100, s.update(false, 30100));
        assertEquals(330100, s.update(false, 40000));
        assertEquals(330100, s.update(false, 330100));
    }

    @Test public void resumingAtDeadlineCancelsAndNewPauseGetsFullInterval() {
        PlaybackSleep s = new PlaybackSleep();
        s.update(true, 0);
        s.update(false, 60000);
        assertEquals(0, s.update(true, 360000));
        assertEquals(660001, s.update(false, 360001));
    }

    @Test public void newSessionDoesNotInheritPreviousPlayback() {
        PlaybackSleep old = new PlaybackSleep();
        old.update(true, 2000);
        assertTrue(old.update(false, 50000) > 0);
        assertEquals(0, new PlaybackSleep().update(false, 50001));
    }
}
