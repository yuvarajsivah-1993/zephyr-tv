package com.gathin.tvhome;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class ManualPreviewTest {
    private final List<String> cards = Arrays.asList("a", "b", "c");

    @Test public void restoresSameCardAfterProviderReorders() {
        assertEquals(1, ManualPreview.start(cards, s -> s, "b", 0));
        assertEquals(0, ManualPreview.start(Arrays.asList("b", "c", "a"), s -> s, "b", 0));
    }

    @Test public void explicitNavigationWrapsBothWays() {
        assertEquals(2, ManualPreview.start(cards, s -> s, "a", -1));
        assertEquals(0, ManualPreview.start(cards, s -> s, "c", 1));
        assertEquals(2, ManualPreview.start(cards, s -> s, "b", 1));
    }

    @Test public void expiredCardAndEmptyProviderHaveSafeFallbacks() {
        assertEquals(0, ManualPreview.start(cards, s -> s, "expired", 0));
        assertEquals(2, ManualPreview.start(cards, s -> s, "expired", -1));
        assertEquals(0, ManualPreview.start(Collections.<String>emptyList(), s -> s, null, 0));
    }
}
