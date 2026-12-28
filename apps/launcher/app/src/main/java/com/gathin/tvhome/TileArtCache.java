package com.gathin.tvhome;

import android.content.Context;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.util.AtomicFile;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/** Ordinary app tiles only. All I/O runs on the existing artwork worker after user unlock. */
final class TileArtCache {
    private static final int MAX = 32;
    private final Context context;
    private final File directory;
    private final String configuration;
    private int hits;

    TileArtCache(Context ctx) {
        context = ctx;
        directory = new File(ctx.getCacheDir(), "oneplus-tiles-v1");
        Configuration config = ctx.getResources().getConfiguration();
        configuration = Build.FINGERPRINT + "|" + config.getLocales().toLanguageTags()
                + "|" + config.densityDpi + "|" + config.uiMode + "|" + config.getLayoutDirection();
    }

    static String key(String config, String component, String apk, int banner, boolean icon) {
        return config + "|" + component + "|" + apk + "|" + banner + "|" + icon;
    }

    String keyFor(ResolveInfo info, boolean icon) {
        android.content.pm.ActivityInfo a = info.activityInfo;
        return key(configuration, a.packageName + "/" + a.name, a.applicationInfo.sourceDir,
                a.banner == 0 ? a.applicationInfo.banner : a.banner, icon);
    }

    int hits() { return hits; }

    private AtomicFile slot(int index) {
        return new AtomicFile(new File(directory, "tile-" + index));
    }

    // Slot order bounds disk usage. Check the identity even after reorder or package replacement.
    Drawable read(int index, String key) {
        if (index >= MAX) return null;
        try (DataInputStream stream = new DataInputStream(slot(index).openRead())) {
            if (!key.equals(stream.readUTF())) return null;
            Bitmap bitmap = BitmapFactory.decodeStream(stream);
            if (bitmap == null || bitmap.getWidth() != 400 || bitmap.getHeight() != 225) return null;
            hits++;
            return new BitmapDrawable(context.getResources(), bitmap);
        } catch (IOException | RuntimeException miss) {
            return null;
        }
    }

    void save(int index, String key, Drawable.ConstantState state) {
        if (index >= MAX || state == null || Thread.currentThread().isInterrupted()) return;
        AtomicFile file = slot(index);
        FileOutputStream out = null;
        try {
            Drawable copy = state.newDrawable(context.getResources()).mutate();
            Bitmap tile = Bitmap.createBitmap(400, 225, Bitmap.Config.ARGB_8888);
            copy.setBounds(0, 0, 400, 225);
            copy.draw(new Canvas(tile));
            out = file.startWrite();
            DataOutputStream stream = new DataOutputStream(out);
            stream.writeUTF(key);
            if (!tile.compress(Bitmap.CompressFormat.PNG, 100, stream)) throw new IOException();
            file.finishWrite(out);
        } catch (IOException | RuntimeException ignored) {
            if (out != null) file.failWrite(out);
        }
    }
}
