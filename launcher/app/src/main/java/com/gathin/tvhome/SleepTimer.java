package com.gathin.tvhome;

import android.accessibilityservice.AccessibilityService;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/**
 * The control centre's sleep timer: after the chosen minutes the TV goes to standby through the key helper's
 * lock-screen action (as the 1+ button does). Kept in the launcher's process, which the bound key helper keeps
 * alive; a restart of the TV clears it, as a TV's own sleep timer does.
 */
final class SleepTimer {
    /** The choices OK steps through, in minutes; 0 is off. */
    static final int[] STEPS = {0, 15, 30, 60, 90};
    private static final Handler HANDLER = new Handler(Looper.getMainLooper());
    private static long endsAt;
    private static android.app.Application screenContext;
    private static final android.content.BroadcastReceiver SCREEN_OFF = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context context, android.content.Intent intent) {
            // A manual standby fulfils the timer. Do not sleep again after waking.
            set(0);
        }
    };
    private static void clearScreenReceiver() {
        if (screenContext != null) screenContext.unregisterReceiver(SCREEN_OFF);
        screenContext = null;
    }
    private static MediaMonitor monitor;
    private static Runnable labelChanged;

    static void watchLabel(Runnable listener) { labelChanged = listener; }
    static void forgetLabel(Runnable listener) {
        if (labelChanged == listener) labelChanged = null;
    }

    static boolean watchingMedia() { return monitor != null; }

    private static final class MediaMonitor extends AudioManager.AudioPlaybackCallback {
        private final AudioManager audio;
        private final PlaybackSleep session = new PlaybackSleep();

        MediaMonitor(AudioManager audio) { this.audio = audio; }

        @Override public void onPlaybackConfigChanged(java.util.List<AudioPlaybackConfiguration> configs) {
            if (this != monitor) return;
            boolean active = false;
            for (AudioPlaybackConfiguration config : configs) {
                if (config.getAudioAttributes().getUsage() == AudioAttributes.USAGE_MEDIA) {
                    active = true;
                    break;
                }
            }
            long now = SystemClock.elapsedRealtime();
            long deadline = session.update(active, now);
            if (deadline != endsAt) scheduleAt(deadline);
        }

        boolean verify() {
            try {
                onPlaybackConfigChanged(audio.getActivePlaybackConfigurations());
                return true;
            } catch (RuntimeException unavailable) {
                set(0); // Fail awake when the firmware stops exposing playback.
                return false;
            }
        }
    }

    private static void stopMonitoring() {
        MediaMonitor old = monitor;
        monitor = null;
        if (old != null) old.audio.unregisterAudioPlaybackCallback(old);
    }

    static boolean afterMedia(android.content.Context context) {
        AudioManager audio = context.getSystemService(AudioManager.class);
        if (!BuildConfig.ONEPLUS_TV || audio == null || !available()) return false;
        MediaMonitor next = new MediaMonitor(audio);
        try {
            audio.registerAudioPlaybackCallback(next, HANDLER);
        } catch (RuntimeException unsupported) {
            return false;
        }
        set(0);
        monitor = next;
        watchScreen();
        return next.verify();
    }

    private static void watchScreen() {
        if (!BuildConfig.ONEPLUS_TV || !available()) return;
        AccessibilityService helper = InputKeyService.running != null ? InputKeyService.running : HomeKeyService.running;
        screenContext = helper.getApplication();
        screenContext.registerReceiver(SCREEN_OFF, new android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_OFF));
    }

    private static final Runnable WARN = () -> {
        AccessibilityService service = InputKeyService.running != null ? InputKeyService.running : HomeKeyService.running;
        if (service != null && endsAt != 0) android.widget.Toast.makeText(service,
                "Standby in 1 minute · Open Sleep to extend", android.widget.Toast.LENGTH_LONG).show();
    };
    private static final Runnable SLEEP = () -> {
        if (monitor != null && (!monitor.verify() || endsAt == 0 || endsAt > SystemClock.elapsedRealtime())) return;
        stopMonitoring();
        clearScreenReceiver();
        endsAt = 0;
        AccessibilityService helper = InputKeyService.running != null ? InputKeyService.running : HomeKeyService.running;
        boolean slept = helper != null && helper.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN);
        if (BuildConfig.ONEPLUS_TV) android.util.Log.i("ZephyrTimer", "Standby accepted=" + slept);
    };

    private SleepTimer() {}

    /** Whether the TV can be put to sleep at all: the key helper must be running. */
    static boolean available() {
        return InputKeyService.running != null || HomeKeyService.running != null;
    }

    /** Minutes left, rounded up; 0 when off. */
    static int minutesLeft() {
        if (endsAt == 0) return 0;
        long left = endsAt - SystemClock.elapsedRealtime();
        return left <= 0 ? 0 : (int) ((left + 59_999) / 60_000);
    }

    /** The next step after what is set now (the smallest step above the time left), wrapping to off. */
    static int next() {
        int left = minutesLeft();
        for (int step : STEPS) if (step > left) return step;
        return 0;
    }

    static long nextLabelChange() {
        long left = endsAt - SystemClock.elapsedRealtime();
        return left <= 0 ? 0 : (left - 1) % 60000 + 1;
    }

    static void set(int minutes) {
        setAt(minutes, 0);
    }

    static void setAt(int minutes, int seconds) {
        stopMonitoring();
        clearScreenReceiver();
        long delay = minutes * 60_000L - seconds * 1000L;
        if (delay > 0) watchScreen();
        scheduleAt(delay > 0 ? SystemClock.elapsedRealtime() + delay : 0);
    }

    private static void scheduleAt(long deadline) {
        HANDLER.removeCallbacks(SLEEP);
        HANDLER.removeCallbacks(WARN);
        endsAt = deadline;
        long delay = deadline == 0 ? 0 : Math.max(1, deadline - SystemClock.elapsedRealtime());
        if (labelChanged != null) labelChanged.run();
        if (BuildConfig.ONEPLUS_TV) android.util.Log.i("ZephyrTimer", "Delay ms=" + delay);
        if (delay > 0) HANDLER.postDelayed(SLEEP, delay);
        if (BuildConfig.ONEPLUS_TV && delay > 60000) HANDLER.postDelayed(WARN, delay - 60000);
    }
}
