package com.gathin.tvhome;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.graphics.Rect;
import android.os.Handler;
import android.os.HandlerThread;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

/**
 * The original, synthesized 150 ms focus tap. Loaded once and played on the TV's interface audio channel.
 */
final class NavigationTone implements AutoCloseable {
    /** A soft tap under the picture's sound, a share of the interface volume (0.55, 0.28 and 0.15 were all too present). */
    private static final float VOLUME = 0.08f;
    private final SoundPool pool;
    private final int tone;
    private volatile boolean loaded;
    private Handler playback;
    private boolean closed;
    private final Context app;
    private final Runnable tap = this::playIfEnabled;

    NavigationTone(Context context) {
        app = context.getApplicationContext();
        pool = new SoundPool.Builder().setMaxStreams(1)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build())
                .build();
        pool.setOnLoadCompleteListener((source, sample, status) -> loaded = status == 0);
        tone = pool.load(context, R.raw.home_focus, 1);
    }

    void play(Context context) {
        if (closed || !loaded) return;
        if (!BuildConfig.ONEPLUS_TV) {
            playIfEnabled();
            return;
        }
        // The first SoundPool.play after standby can wait on the OnePlus audio HAL.
        // Keep only the latest pending tap so navigation never queues a run of sounds.
        if (playback == null) {
            HandlerThread worker = new HandlerThread("Home focus audio");
            worker.start();
            playback = new Handler(worker.getLooper());
        }
        playback.removeCallbacks(tap);
        playback.post(tap);
    }

    private void playIfEnabled() {
        if (loaded && HomeCollections.navigationSounds(app)
                && Settings.System.getInt(app.getContentResolver(), Settings.System.SOUND_EFFECTS_ENABLED, 1) != 0) {
            pool.play(tone, VOLUME, VOLUME, 1, 0, 1f);
        }
    }

    /**
     * Makes a D-pad focus move that no view handled, instead of leaving it to Android: Android sounds its own
     * click for every move it makes (and this firmware turns that click back on whenever Home comes up), so
     * the launcher's off switch could not silence it. Moved here, a move sounds this tone or nothing. True when
     * focus moved; false leaves the key to Android (an edge, where Android finds nothing either).
     */
    static boolean move(Window window, KeyEvent event, NavigationTone tone, Context context) {
        if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
        int direction;
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_UP: direction = View.FOCUS_UP; break;
            case KeyEvent.KEYCODE_DPAD_DOWN: direction = View.FOCUS_DOWN; break;
            case KeyEvent.KEYCODE_DPAD_LEFT: direction = View.FOCUS_LEFT; break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: direction = View.FOCUS_RIGHT; break;
            default: return false;
        }
        View focused = window.getCurrentFocus();
        if (focused == null) return false;
        View next = focused.focusSearch(direction);
        if (next == null || next == focused) return false;
        // Hand the old focus's place over, as Android does, so the move lands on the nearest view.
        ViewGroup root = (ViewGroup) window.getDecorView();
        Rect from = new Rect();
        focused.getFocusedRect(from);
        root.offsetDescendantRectToMyCoords(focused, from);
        root.offsetRectIntoDescendantCoords(next, from);
        if (!next.requestFocus(direction, from)) return false;
        if (tone != null) tone.play(context);
        return true;
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        loaded = false;
        if (playback == null) {
            pool.release();
        } else {
            playback.removeCallbacks(tap);
            // Release after any in-flight play, without waiting for it on the UI thread.
            playback.post(pool::release);
            playback.getLooper().quitSafely();
        }
    }
}
