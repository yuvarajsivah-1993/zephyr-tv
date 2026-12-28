package com.gathin.tvhome;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class PreviewStartupTest {
    @Test public void earlyProviderMissesBackOffThenReturnToNormal() {
        assertEquals(300_000L, TvContentHome.refreshDelay(0));
        assertEquals(10_000L, TvContentHome.refreshDelay(1));
        assertEquals(30_000L, TvContentHome.refreshDelay(2));
        assertEquals(60_000L, TvContentHome.refreshDelay(3));
        assertEquals(300_000L, TvContentHome.refreshDelay(4));
    }
}
