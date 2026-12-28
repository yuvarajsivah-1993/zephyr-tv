package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;

final class TvExperience {
    static final String CINEMA = "cinema", LAYOUT = "home_layout", MUTE = "double_mute",
            BACK = "double_back", WIDGET = "resume_widget";

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(Config.SETTINGS_NAME, 0);
    }

    static boolean active(Context c, String key) {
        return BuildConfig.ONEPLUS_TV && prefs(c).getBoolean(key, false);
    }

    static void cinema(Context c, boolean on) {
        SharedPreferences p = prefs(c);
        p.edit().putBoolean(CINEMA, on).putLong(Config.SETTINGS_REVISION_KEY,
                p.getLong(Config.SETTINGS_REVISION_KEY, 0) + 1).apply();
    }

    static int minutesLeft(int position, int duration) {
        return position <= 0 || position >= duration ? 0 : (int)((duration - position + 59999L) / 60000);
    }

    static int until(int now, int target) {
        return (target - now + 1439) % 1440 + 1;
    }

    static boolean menuPair(long first, long second, boolean enabled) {
        return enabled && first > 0 && second >= first && second - first <= 350;
    }

    static int timerChoice(int index, int left) {
        if (index == 7) return left > 0 ? left + 15 : 120;
        if (index == 8) return 1;
        return new int[]{0, 15, 30, 45, 60, 90}[index];
    }

    static int battery(int percent) {
        return percent >= 0 && percent <= 100 ? percent : -1;
    }
}
