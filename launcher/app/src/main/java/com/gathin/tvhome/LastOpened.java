package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.text.format.DateUtils;

import java.util.Locale;

/**
 * When an app was last opened from Home, for the cinematic shelf's "Last opened" line: the launcher notes the
 * time whenever it opens an app. No permission and nothing read from other apps, so an app started some other
 * way (a remote's own Netflix button) shows the last time Home opened it.
 */
final class LastOpened {
    private static final String PREFS = "last_opened";

    // Preserve the shelf's historical timestamps. Only the switcher is scoped to this boot.
    private static final String BOOT = "boot:";
    private static final long PROCESS = -1L - (System.currentTimeMillis() & Long.MAX_VALUE);

    static long session(Context ctx) {
        try {
            int count = Settings.Global.getInt(ctx.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
            if (count >= 0) return count;
        } catch (SecurityException ignored) {
            // Some firmware hides BOOT_COUNT. Fall back to this launcher process.
        }
        return PROCESS;
    }

    static long recentTime(long opened, long recordedSession, long currentSession) {
        return recordedSession == currentSession ? opened : 0L;
    }

    static long recent(Context ctx, String pkg, long currentSession) {
        SharedPreferences store = prefs(ctx);
        return recentTime(store.getLong(pkg, 0L), store.getLong(BOOT + pkg, Long.MIN_VALUE), currentSession);
    }

    private LastOpened() {
    }

    /** Notes that Home just opened this app. */
    static void record(Context ctx, String pkg) {
        SharedPreferences store = prefs(ctx);
        SharedPreferences.Editor edit = store.edit().putLong(pkg, System.currentTimeMillis()).putLong(BOOT + pkg, session(ctx));
        QuickSwitch.remember(store, edit, pkg);
        edit.apply();
    }

    /** Milliseconds since the epoch, or 0 when Home never opened the app. */
    static long get(Context ctx, String pkg) {
        return pkg == null ? 0L : prefs(ctx).getLong(pkg, 0L);
    }

    static void remove(Context ctx, String pkg) {
        prefs(ctx).edit().remove(pkg).remove(BOOT + pkg).apply();
    }

    static void clear(Context ctx) {
        prefs(ctx).edit().clear().apply();
    }

    /**
     * "5 minutes ago" within the hour, then the day and the time: "today, 11:40 am", "yesterday, 9:40 pm",
     * "3 days ago, 9:40 pm", "Oct 12, 9:40 pm". The parts are Android's own wording in the TV's language.
     */
    static String describe(Context ctx, long when) {
        long now = System.currentTimeMillis();
        // Under a minute Android says "0 minutes ago"; one minute reads better.
        when = Math.min(when, now - DateUtils.MINUTE_IN_MILLIS);
        if (now - when < DateUtils.HOUR_IN_MILLIS) {
            return DateUtils.getRelativeTimeSpanString(when, now, DateUtils.MINUTE_IN_MILLIS).toString();
        }
        String day = DateUtils.getRelativeTimeSpanString(when, now, DateUtils.DAY_IN_MILLIS).toString();
        // It follows "Last opened" mid-sentence: "yesterday", not "Yesterday". Month names keep their capital.
        if (Locale.getDefault().getLanguage().equals("en") && (day.startsWith("Yesterday") || day.startsWith("Today"))) {
            day = Character.toLowerCase(day.charAt(0)) + day.substring(1);
        }
        return day + ", " + DateUtils.formatDateTime(ctx, when, DateUtils.FORMAT_SHOW_TIME);
    }

    static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
