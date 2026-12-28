package com.gathin.tvhome;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class TvWatchHistoryTest {
    @Test public void staysClearedWhenAnAppRepublishesTheSameEpisodeWithNewEngagement() {
        Set<String> hidden = new HashSet<>();
        hidden.add(TvWatchHistory.identity("example.tv", "Series", "First", "old-id", "1", "1"));
        String republished = TvWatchHistory.identity("example.tv", " series ", "First", "new-id", "1", "1");
        String nextEpisode = TvWatchHistory.identity("example.tv", "Series", "Second", "old-id", "1", "2");
        assertTrue(TvWatchHistory.hidden(hidden.contains(republished), 0, 500));
        assertFalse(TvWatchHistory.hidden(hidden.contains(nextEpisode), 0, 500));
    }

    @Test public void keepsLegacyClearAndSeparatesPublishers() {
        Set<String> hidden = new HashSet<>();
        hidden.add(TvWatchHistory.identity("example.tv", "Same Movie", null, null, null, null));
        String otherPublisher = TvWatchHistory.identity("another.tv", "Same Movie", null, null, null, null);
        assertTrue(TvWatchHistory.hidden(false, 300, 300));
        assertFalse(TvWatchHistory.hidden(hidden.contains(otherPublisher), 300, 500));
    }
}
