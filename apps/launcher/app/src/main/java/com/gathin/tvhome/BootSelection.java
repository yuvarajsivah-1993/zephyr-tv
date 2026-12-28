package com.gathin.tvhome;

/** A boot shortcut is only a request. Resolve it against the current, unlocked dock. */
final class BootSelection {
    private final String[] keys;
    private int index;
    private boolean pending;

    BootSelection(String[] keys) {
        if (keys.length == 0) throw new IllegalArgumentException();
        this.keys = keys.clone();
    }

    int index() { return index; }
    String key() { return keys[index]; }
    boolean pending() { return pending; }
    void confirm() { pending = true; }
    void cancel() { pending = false; }
    void move(int delta) {
        cancel();
        index = Math.max(0, Math.min(keys.length - 1, index + delta));
    }

    boolean consume(String liveKey, boolean foreground) {
        boolean launch = pending && foreground && key().equals(liveKey);
        cancel();
        return launch;
    }
}
