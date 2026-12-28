package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ResolveInfo;
import android.os.Build;

import java.util.HashMap;
import java.util.Map;

/** Cache only display text. PackageManager still decides which components are present and launchable. */
final class TileLabels {
    private final SharedPreferences store;
    private final String configuration;
    private final Map<String, String> current = new HashMap<>();

    TileLabels(Context ctx) {
        store = ctx.getSharedPreferences("tile_labels", Context.MODE_PRIVATE);
        configuration = Build.FINGERPRINT + "|" + ctx.getResources().getConfiguration().getLocales().toLanguageTags();
    }

    static String key(String configuration, String component, String apk, int label, int activityLabel) {
        return configuration + "|" + component + "|" + apk + "|" + label + "|" + activityLabel;
    }

    String label(Context ctx, ResolveInfo info, String component) {
        // Installed APK paths change on replacement. Firmware builds cover system apps at fixed paths.
        String id = key(configuration, component, info.activityInfo.applicationInfo.sourceDir,
                info.labelRes, info.activityInfo.labelRes);
        String label = store.getString(id, null);
        if (label == null) label = String.valueOf(info.loadLabel(ctx.getPackageManager()));
        current.put(id, label);
        return label;
    }

    void save() {
        if (current.equals(store.getAll())) return;
        SharedPreferences.Editor edit = store.edit().clear();
        for (Map.Entry<String, String> entry : current.entrySet()) edit.putString(entry.getKey(), entry.getValue());
        edit.apply();
    }
}
