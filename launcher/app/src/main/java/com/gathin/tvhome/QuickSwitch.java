package com.gathin.tvhome;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;

/** Only successful launches by Zephyr. No window monitoring or usage access. */
final class QuickSwitch {
    static final int GAP = 290;
    static final String DOUBLE = "double_home", HOLD = "hold_home";
    private static final String ORDER = "switch:order";

    static boolean enabled(Context c, String key) {
        return BuildConfig.ONEPLUS_TV && c.getSharedPreferences(Config.SETTINGS_NAME, 0).getBoolean(key, true);
    }

    static String promote(String list, String pkg) {
        StringBuilder result = new StringBuilder(pkg);
        int count = 1;
        for (String other : list.split(",")) {
            if (!other.isEmpty() && !other.equals(pkg) && count++ < 5) result.append(',').append(other);
        }
        return result.toString();
    }

    static boolean eligible(String pkg) {
        return pkg != null && !pkg.isEmpty() && !pkg.equals(BuildConfig.APPLICATION_ID)
                && !pkg.equals("com.android.systemui") && !pkg.contains(".settings")
                && !pkg.contains(".tvsettings") && !pkg.contains("permissioncontroller");
    }

    static void remember(SharedPreferences store, SharedPreferences.Editor edit, String pkg) {
        if (BuildConfig.ONEPLUS_TV && eligible(pkg))
            edit.putString(ORDER, promote(store.getString(ORDER, ""), pkg));
    }

    static List<String> recent(Context c) {
        List<String> result = new ArrayList<>();
        long boot = LastOpened.session(c);
        for (String pkg : LastOpened.prefs(c).getString(ORDER, "").split(",")) {
            if (eligible(pkg) && LastOpened.recent(c, pkg, boot) > 0 && intent(c, pkg) != null)
                result.add(pkg);
        }
        return result;
    }

    private static Intent intent(Context c, String pkg) {
        Intent i = c.getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
        return i != null ? i : c.getPackageManager().getLaunchIntentForPackage(pkg);
    }

    static boolean open(Context c, String pkg) {
        try {
            Intent i = intent(c, pkg);
            if (i == null) return false;
            c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
            LastOpened.record(c, pkg);
            return true;
        } catch (android.content.ActivityNotFoundException | SecurityException ex) {
            return false;
        }
    }

    static boolean previous(Context c, boolean fromHome) {
        List<String> apps = recent(c);
        int index = fromHome ? 0 : 1;
        return index < apps.size() && open(c, apps.get(index));
    }

    static final class Taps {
        private long first = -1;
        boolean fromHome;
        boolean tap(long time, boolean home) {
            if (first >= 0 && time >= first && time - first <= GAP) {
                first = -1;
                return true;
            }
            first = time;
            fromHome = home;
            return false;
        }
        void reset() { first = -1; }
    }
}
