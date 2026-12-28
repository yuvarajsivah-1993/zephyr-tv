package com.gathin.tvhome;

import org.junit.Test;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;

public final class TvPreviewOrderTest {
    @Test public void takesAtMostFiveDistinctBannersPerApp() {
        assertEquals(Arrays.asList("A1", "B1", "C1", "D1", "A2", "B2", "A3", "A4", "A5"),
                select("A1", "A1", "A2", "A3", "A4", "A5", "A6", "B1", "B2", "C1", "D1"));
        assertEquals(Arrays.asList("A1", "B1", "A2"), select("A1", "A1", "A2", "B1"));
        assertEquals(Collections.emptyList(), select());
    }

    @Test public void ranksLiveSportsThenNewestReleasesBeforePublisherOrder() {
        List<String> cards = Arrays.asList("A0", "B9", "C0", "A8", "C7", "A6", "D0", "B0");
        assertEquals(Arrays.asList("C7", "B9", "A8", "A6", "D0", "C0", "B0", "A0"),
                TvPreviewOrder.select(cards, card -> card.substring(0, 1), card -> card, card ->
                        card.equals("C7") ? Long.MAX_VALUE : Character.digit(card.charAt(1), 10)));
    }

    @Test public void requiresLiveOrCurrentlyScheduledSportsAndPreciseRecentDates() {
        LocalDate today = LocalDate.of(2026, 11, 29);
        assertEquals(Long.MAX_VALUE, TvPreviewOrder.priority("SPORTS", false, 5, 20, null, 10, today));
        assertEquals(Long.MAX_VALUE, TvPreviewOrder.priority("SPORTS", true, 0, 0, null, 10, today));
        assertEquals(0, TvPreviewOrder.priority("SPORTS", true, 11, 20, null, 10, today));
        assertEquals(0, TvPreviewOrder.priority("SPORTS", true, 1, 10, null, 10, today));
        assertEquals(0, TvPreviewOrder.priority("MOVIES", true, 0, 0, null, 10, today));
        assertEquals(0, TvPreviewOrder.priority(null, false, 0, 0, "2026", 10, today));
        assertEquals(0, TvPreviewOrder.priority(null, false, 0, 0, "2026-11-30", 10, today));
        assertEquals(0, TvPreviewOrder.priority(null, false, 0, 0, "2026-03-01", 10, today));
        assertEquals(today.toEpochDay(), TvPreviewOrder.priority(null, false, 0, 0,
                "2026-11-29T10:00:00Z", 10, today));
    }

    private List<String> select(String... cards) {
        return TvPreviewOrder.select(Arrays.asList(cards), card -> card.substring(0, 1), card -> card, card -> 0);
    }
}
