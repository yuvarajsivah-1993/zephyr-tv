package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

final class TvPreviewSettings {
    private static final String FEATURED = "tv_preview_featured";
    private static final String SOURCES = "tv_preview_sources";
    private static final String FOLLOW_DOCK = "tv_preview_follow_dock";
    private static final String WATCH_CLEARED = "tv_watch_cleared_at";
    private static final String WATCH_HIDDEN = "tv_watch_hidden";
    private static final String YOUTUBE = "com.google.android.youtube.tv";

    private TvPreviewSettings() {}

    static boolean featured(Context context) {
        return !TvExperience.active(context, TvExperience.CINEMA) && preferences(context).getBoolean(FEATURED, true);
    }

    static void setFeatured(Context context, boolean featured) {
        preferences(context).edit().putBoolean(FEATURED, featured).apply();
    }

    /** The banner shows the focused dock app's own titles (true) or one rotation across all apps. */
    static boolean followsDock(Context context) {
        return !BuildConfig.ONEPLUS_TV && preferences(context).getBoolean(FOLLOW_DOCK, true);
    }

    // Keep this out of the device-protected boot dock. Store only the provider and row id.
    static String chosenCard(Context context) {
        return preferences(context).getString("tv_preview_chosen", null);
    }

    static void rememberCard(Context context, String key) {
        if (!key.equals(chosenCard(context))) preferences(context).edit().putString("tv_preview_chosen", key).apply();
    }

    static void setFollowsDock(Context context, boolean follow) {
        preferences(context).edit().putBoolean(FOLLOW_DOCK, follow).apply();
    }

    static Set<String> sources(Context context) {
        return preferences(context).getStringSet(SOURCES, null);
    }

    static boolean includes(Set<String> sources, String packageName) {
        return sources == null ? !YOUTUBE.equals(packageName) : sources.contains(packageName);
    }

    static long watchClearedAt(Context context) {
        return preferences(context).getLong(WATCH_CLEARED, 0L);
    }

    static Set<String> hiddenWatchCards(Context context) {
        return new HashSet<>(preferences(context).getStringSet(WATCH_HIDDEN, Collections.emptySet()));
    }

    static void hideWatchCards(Context context, Set<String> identities) {
        if (identities.isEmpty()) return;
        Set<String> hidden = hiddenWatchCards(context);
        if (hidden.addAll(identities)) preferences(context).edit().putStringSet(WATCH_HIDDEN, hidden).apply();
    }

    static void restoreWatchList(Context context) {
        preferences(context).edit().remove(WATCH_CLEARED).remove(WATCH_HIDDEN).apply();
    }

    static void setSources(Context context, Set<String> sources) {
        SharedPreferences.Editor edit = preferences(context).edit();
        if (sources == null) edit.remove(SOURCES);
        else edit.putStringSet(SOURCES, sources);
        edit.apply();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(Config.SETTINGS_NAME, Context.MODE_PRIVATE);
    }
}
