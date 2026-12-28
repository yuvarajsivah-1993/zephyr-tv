package com.gathin.tvhome;

import android.app.KeyguardManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.util.AtomicFile;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/** OnePlus Direct Boot surface. Only ordinary dock apps, never programme art, history or folders. */
final class BootDock extends View {
    private static final String TAG = "TvHomeStartup";
    static final int MAX = 8;
    private static final int WIDTH = 160, HEIGHT = 90;
    private final Bitmap strip;
    private final String[] keys;
    private final android.graphics.Rect src = new android.graphics.Rect();

    Bitmap tile(String key) {
        for (int i = 0; i < keys.length; i++) {
            if (keys[i].equals(key)) return Bitmap.createBitmap(strip, i * WIDTH, 0, WIDTH, HEIGHT);
        }
        return null;
    }
    final BootSelection selection;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF rect = new RectF();
    private boolean drawn, reported;

    private BootDock(Context context, String[] keys, Bitmap strip) {
        super(context);
        this.strip = strip;
        this.keys = keys;
        selection = new BootSelection(keys);
        setFocusableInTouchMode(true);
        setFocusable(true);
        setBackgroundColor(0xff101318);
    }

    private static AtomicFile file(Context ctx) {
        return new AtomicFile(new File(ctx.createDeviceProtectedStorageContext().getFilesDir(), "boot-dock-v1"));
    }

    static synchronized void save(Context ctx, String[] keys, Drawable[] tiles) {
        AtomicFile cache = file(ctx);
        if (keys.length == 0 || ctx.getSystemService(KeyguardManager.class).isDeviceSecure()) {
            cache.delete();
            return;
        }
        FileOutputStream out = null;
        try {
            Bitmap strip = Bitmap.createBitmap(WIDTH * keys.length, HEIGHT, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(strip);
            for (int i = 0; i < keys.length; i++) {
                tiles[i].setBounds(i * WIDTH, 0, (i + 1) * WIDTH, HEIGHT);
                tiles[i].draw(canvas);
            }
            out = cache.startWrite();
            DataOutputStream data = new DataOutputStream(out);
            data.writeInt(keys.length);
            for (String key : keys) data.writeUTF(key);
            if (!strip.compress(Bitmap.CompressFormat.PNG, 100, data)) throw new IOException();
            cache.finishWrite(out);
            Log.i(TAG, "Boot dock stored: " + keys.length);
        } catch (IOException | RuntimeException e) {
            if (out != null) cache.failWrite(out);
            Log.w(TAG, "Boot dock save failed", e);
        }
    }

    static synchronized BootDock read(Context ctx) {
        try {
            if (ctx.getSystemService(KeyguardManager.class).isDeviceSecure()) return null;
            try (DataInputStream data = new DataInputStream(file(ctx).openRead())) {
                int count = data.readInt();
                if (count < 1 || count > MAX) return null;
                String[] keys = new String[count];
                for (int i = 0; i < count; i++) keys[i] = data.readUTF();
                Bitmap strip = BitmapFactory.decodeStream(data);
                if (strip == null || strip.getWidth() != count * WIDTH || strip.getHeight() != HEIGHT) return null;
                return new BootDock(ctx, keys, strip);
            }
        } catch (IOException | RuntimeException unavailable) {
            return null;
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int n = strip.getWidth() / WIDTH;
        float slot = getWidth() * 0.86f / n;
        float w = Math.min(slot * 0.91f, getHeight() * 0.31f), h = w * HEIGHT / WIDTH;
        float top = getHeight() * 0.70f;
        for (int i = 0; i < n; i++) {
            float x = getWidth() / 2f + (i - (n - 1) / 2f) * slot;
            rect.set(x - w / 2, top, x + w / 2, top + h);
            src.set(i * WIDTH, 0, (i + 1) * WIDTH, HEIGHT);
            canvas.drawBitmap(strip, src, rect, paint);
            if (i == selection.index()) {
                float gap = w / 45f;
                rect.inset(-gap, -gap);
                paint.setColor(Color.WHITE);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(gap * 0.7f);
                canvas.drawRoundRect(rect, gap, gap, paint);
                paint.setStyle(Paint.Style.FILL);
            }
        }
        paint.setColor(Color.WHITE);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(getHeight() * 0.032f);
        canvas.drawText(getContext().getString(selection.pending() ? R.string.boot_queued : R.string.boot_select),
                getWidth() / 2f, top - getHeight() * 0.07f, paint);
        if (!drawn) {
            drawn = true;
            post(this::reportReady);
        }
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) reportReady();
    }

    private void reportReady() {
        if (reported || !drawn || !hasWindowFocus() || !isFocused() || !isShown()) return;
        reported = true;
        Log.i(TAG, "Boot dock drawn and focused at " + SystemClock.elapsedRealtime() + " ms");
    }

    @Override public boolean onKeyDown(int code, KeyEvent event) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT: selection.move(-1); break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: selection.move(1); break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER: selection.confirm(); break;
            case KeyEvent.KEYCODE_BACK: selection.cancel(); break;
            default: return super.onKeyDown(code, event);
        }
        invalidate();
        Log.i(TAG, "Boot dock handled key at " + SystemClock.elapsedRealtime() + " ms");
        return true;
    }
}
