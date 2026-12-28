package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Folders contain stable component keys. All edits are written as one preference value. */
final class HomeCollections {
    private static final String PREFS = "home_collections";
    static final String FOLDER_PREFIX = "home-folder-";

    static final class Folder {
        final String id;
        String name;
        final List<String> members = new ArrayList<>();

        Folder(String id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    private final Context context;
    final List<Folder> folders = new ArrayList<>();

    HomeCollections(Context context) {
        this.context = context;
        try {
            JSONArray saved = new JSONArray(prefs(context).getString("folders", "[]"));
            for (int i = 0; i < saved.length(); i++) {
                JSONObject item = saved.optJSONObject(i);
                if (item == null) continue;
                String id = item.optString("id");
                JSONArray members = item.optJSONArray("members");
                if (!id.startsWith(FOLDER_PREFIX) || members == null) continue;
                Folder folder = new Folder(id, item.optString("name"));
                for (int j = 0; j < members.length(); j++) {
                    String key = members.optString(j);
                    if (!key.isEmpty()) folder.members.add(key);
                }
                if (!folder.name.isEmpty() && !folder.members.isEmpty()) folders.add(folder);
            }
        } catch (JSONException ignored) {
            // A malformed saved value leaves the apps visible at Home.
        }
    }

    Folder find(String id) {
        for (Folder folder : folders) if (folder.id.equals(id)) return folder;
        return null;
    }

    Folder create(String name) {
        Folder folder = new Folder(FOLDER_PREFIX + UUID.randomUUID(), name);
        folders.add(folder);
        return folder;
    }

    void move(String key, Folder destination) {
        for (Folder folder : folders) folder.members.remove(key);
        if (destination != null) destination.members.add(key);
        folders.removeIf(folder -> folder.members.isEmpty());
        save();
    }

    void save() {
        JSONArray saved = new JSONArray();
        try {
            for (Folder folder : folders) {
                saved.put(new JSONObject().put("id", folder.id).put("name", folder.name)
                        .put("members", new JSONArray(folder.members)));
            }
            prefs(context).edit().putString("folders", saved.toString()).apply();
        } catch (JSONException ignored) {
            // All keys and values are strings and nested arrays.
        }
    }

    static boolean navigationSounds(Context context) {
        return !TvExperience.active(context, TvExperience.CINEMA) && prefs(context).getBoolean("navigation_sounds", true);
    }

    static void setNavigationSounds(Context context, boolean enabled) {
        prefs(context).edit().putBoolean("navigation_sounds", enabled).apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
