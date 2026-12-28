package com.gathin.tvhome;

/** State for a single opt-in session. Brief media sounds cannot arm the timer. */
final class PlaybackSleep {
    static final long MIN_PLAY_MS = 30_000L;
    static final long QUIET_MS = 300_000L;
    private long playingSince = -1;
    private boolean armed;
    private long deadline;

    long update(boolean playing, long now) {
        if (playing) {
            if (playingSince < 0) playingSince = now;
            deadline = 0;
        } else if (playingSince >= 0) {
            if (now - playingSince >= MIN_PLAY_MS) armed = true;
            playingSince = -1;
            if (armed) deadline = now + QUIET_MS;
        }
        return deadline;
    }
}
