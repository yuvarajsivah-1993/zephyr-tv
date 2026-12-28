package com.gathin.tvhome;

/** For TVs that consume volume keys and deliver only music-stream state changes. */
final class MuteSequence {
    private boolean last;
    private long first = -1;

    MuteSequence(boolean initial) {
        last = initial;
    }

    boolean changed(boolean muted, long now) {
        if (last == muted) return false;
        last = muted;
        if (first >= 0 && now >= first && now - first <= QuickSwitch.GAP) {
            first = -1;
            return true;
        }
        first = now;
        return false;
    }
}
