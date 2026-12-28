package com.gathin.tvhome;

import java.util.Locale;

/** Identifies a Watch Next item independently of the provider row and its engagement timestamp. */
final class TvWatchHistory {
    private TvWatchHistory() {}

    static String identity(String publisher, String title, String episodeTitle, String providerId,
                           String season, String episode) {
        String programTitle = canonical(title);
        String prefix = publisher + "|" + programTitle.length() + ":" + programTitle;
        if (hasValue(episode)) return prefix + "|episode:" + canonical(season) + "/" + canonical(episode);
        if (hasValue(episodeTitle)) return prefix + "|episode-title:" + canonical(episodeTitle);
        if (hasValue(providerId)) return prefix + "|id:" + providerId.trim();
        return prefix;
    }

    static boolean hidden(boolean identityHidden, long legacyCutoff, long engagement) {
        return identityHidden || (legacyCutoff > 0 && engagement <= legacyCutoff);
    }

    private static boolean hasValue(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private static String canonical(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
