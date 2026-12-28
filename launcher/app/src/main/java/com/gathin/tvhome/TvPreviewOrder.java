package com.gathin.tvhome;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.ToLongFunction;

final class TvPreviewOrder {
    private static final int MAX_PER_APP = 5;
    private static final int MAX_FOR_APP = 8;
    private static final int RECENT_DAYS = 90;

    private TvPreviewOrder() {}

    static long priority(String genre, boolean live, long start, long end, String release,
                         long now, LocalDate today) {
        boolean scheduled = start > 0 && end > start;
        boolean airing = scheduled ? start <= now && now < end : live && (start == 0 || start <= now)
                && (end == 0 || now < end);
        if (airing && genre != null && genre.toLowerCase(Locale.ROOT).contains("sport")) {
            return Long.MAX_VALUE;
        }
        if (release == null || release.length() < 10) return 0;
        try {
            LocalDate date = LocalDate.parse(release.substring(0, 10));
            if (!date.isAfter(today) && !date.isBefore(today.minusDays(RECENT_DAYS))) return date.toEpochDay();
        } catch (DateTimeParseException ignored) {
            // A year alone, or an invalid date, cannot establish a recent release.
        }
        return 0;
    }

    /** The input preserves publisher rank. Prioritize dated releases and live sports before filling gaps. */
    static <T> List<T> select(List<T> ranked, Function<T, String> app,
                              Function<T, String> title, ToLongFunction<T> priority) {
        List<T> candidates = new ArrayList<>(ranked);
        candidates.sort(Comparator.comparingLong(priority).reversed());
        Map<String, Integer> usedByApp = new HashMap<>();
        Map<String, Set<String>> titlesByApp = new HashMap<>();
        Map<String, List<T>> remaining = new LinkedHashMap<>();
        List<T> selected = new ArrayList<>();
        for (T card : candidates) {
            String publisher = app.apply(card);
            if (priority.applyAsLong(card) > 0) {
                add(selected, card, publisher, title, usedByApp, titlesByApp);
            } else {
                remaining.computeIfAbsent(publisher, ignored -> new ArrayList<>()).add(card);
            }
        }
        for (int round = 1; round <= MAX_PER_APP; round++) {
            for (Map.Entry<String, List<T>> group : remaining.entrySet()) {
                String publisher = group.getKey();
                if (usedByApp.getOrDefault(publisher, 0) >= round) continue;
                for (T card : group.getValue()) {
                    if (add(selected, card, publisher, title, usedByApp, titlesByApp)) break;
                }
            }
        }
        return selected;
    }

    /**
     * One app's cards for the banner that follows the dock: dated releases and live sports first, then publisher
     * rank, each title once, at most {@link #MAX_FOR_APP}. Empty when that app publishes nothing.
     */
    static <T> List<T> forApp(List<T> ranked, String pkg, Function<T, String> app,
                              Function<T, String> title, ToLongFunction<T> priority) {
        List<T> candidates = new ArrayList<>();
        for (T card : ranked) if (pkg != null && pkg.equals(app.apply(card))) candidates.add(card);
        candidates.sort(Comparator.comparingLong(priority).reversed());
        Set<String> titles = new HashSet<>();
        List<T> selected = new ArrayList<>();
        for (T card : candidates) {
            if (selected.size() == MAX_FOR_APP) break;
            if (titles.add(title.apply(card).trim().toLowerCase(Locale.ROOT))) selected.add(card);
        }
        return selected;
    }

    private static <T> boolean add(List<T> selected, T card, String publisher, Function<T, String> title,
                                   Map<String, Integer> usedByApp, Map<String, Set<String>> titlesByApp) {
        int used = usedByApp.getOrDefault(publisher, 0);
        if (used == MAX_PER_APP) return false;
        Set<String> titles = titlesByApp.computeIfAbsent(publisher, ignored -> new HashSet<>());
        if (!titles.add(title.apply(card).trim().toLowerCase(Locale.ROOT))) return false;
        selected.add(card);
        usedByApp.put(publisher, used + 1);
        return true;
    }
}
