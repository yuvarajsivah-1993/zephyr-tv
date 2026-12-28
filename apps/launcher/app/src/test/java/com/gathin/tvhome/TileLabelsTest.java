package com.gathin.tvhome;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public class TileLabelsTest {
    @Test public void labelCacheTracksLocaleComponentAndAppUpdates() {
        String original = TileLabels.key("build|en", "pkg/Main", "/old", 0, 7);
        assertEquals(original, TileLabels.key("build|en", "pkg/Main", "/old", 0, 7));
        assertNotEquals(original, TileLabels.key("build|ta", "pkg/Main", "/old", 0, 7));
        assertNotEquals(original, TileLabels.key("build|en", "pkg/Alt", "/old", 0, 7));
        assertNotEquals(original, TileLabels.key("build|en", "pkg/Main", "/new", 0, 7));
        assertNotEquals(original, TileLabels.key("build|en", "pkg/Main", "/old", 0, 8));
    }
}
