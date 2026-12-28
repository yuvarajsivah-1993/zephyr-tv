package com.gathin.tvhome;

import org.junit.Test;
import static org.junit.Assert.*;

public class TileArtCacheTest {
    @Test public void reuseRequiresMatchingAppResourceAndConfiguration() {
        String k = TileArtCache.key("en|320", "a/Main", "/v1", 12, false);
        assertEquals(k, TileArtCache.key("en|320", "a/Main", "/v1", 12, false));
        assertNotEquals(k, TileArtCache.key("ta|320", "a/Main", "/v1", 12, false));
        assertNotEquals(k, TileArtCache.key("en|320", "b/Main", "/v1", 12, false));
        assertNotEquals(k, TileArtCache.key("en|320", "a/Main", "/v2", 12, false));
        assertNotEquals(k, TileArtCache.key("en|320", "a/Main", "/v1", 13, false));
        assertNotEquals(k, TileArtCache.key("en|320", "a/Main", "/v1", 12, true));
    }
}
