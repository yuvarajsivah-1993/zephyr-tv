package com.gathin.tvhome;

import android.app.Dialog;
import android.content.Context;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;

/**
 * A full-screen panel's window that follows the launcher's navigation sound: D-pad moves sound its tap or nothing
 * (NavigationTone.move) and, with navigation sounds off, OK presses make no click. Android would otherwise sound
 * its own click for both, which this firmware keeps switched on.
 */
class QuietDialog extends Dialog {
    private final NavigationTone tone;

    QuietDialog(Context context) {
        super(context);
        tone = new NavigationTone(context);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (getWindow().superDispatchKeyEvent(event)) return true;
        if (NavigationTone.move(getWindow(), event, tone, getContext())) return true;
        return event.dispatch(this, getWindow().getDecorView().getKeyDispatcherState(), this);
    }

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        quietClicks(getWindow().getDecorView(), getContext());
    }

    @Override
    protected void onStop() {
        super.onStop();
        tone.close();
    }

    /** With navigation sounds off, no view under {@code root} clicks on OK; on, they keep Android's default. */
    static void quietClicks(View root, Context context) {
        if (HomeCollections.navigationSounds(context)) return;
        root.setSoundEffectsEnabled(false);
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) quietClicks(group.getChildAt(i), context);
        }
    }
}
