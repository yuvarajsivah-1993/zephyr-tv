package com.gathin.tvhome;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;

public class ResumeSelectionTest {
    private static TvHomeCards.Card card(String id, long when, int position, int duration) {
        return new TvHomeCards.Card(id, id, null, null, null, null, when, 0,
                position, duration, id, null, null);
    }

    @Test public void newestEligibleTitleWinsEvenWhenRowsArriveUnsorted() {
        TvHomeCards.Card pick = card("current", 5, 20, 100);
        assertSame(pick, ControlWidgets.selectResume(Arrays.asList(
                card("older", 3, 40, 100), card("finished", 7, 100, 100),
                card("hidden", 9, 50, 100), pick, card("new", 6, 0, 100)),
                Collections.singleton("hidden"), 0));
    }

    @Test public void noProgressOrHiddenHistoryFallsBackToApp() {
        assertNull(ControlWidgets.selectResume(Arrays.asList(
                card("missing", 400, 50, 0), card("invalid", 500, -1, 80),
                card("cleared", 300, 5, 90), card("dismissed", 380, 5, 100)),
                Collections.singleton("dismissed"), 300));
        assertNull(ControlWidgets.selectResume(Collections.emptyList(), Collections.emptySet(), 0));
    }
}
