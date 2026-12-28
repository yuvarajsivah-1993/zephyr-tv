package com.gathin.tvhome;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;

/** Only the opt-in OnePlus build intercepts Home. No key filter during Direct Boot. */
final class HomeGesture {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final InputKeyService service;
    private final QuickSwitch.Taps taps = new QuickSwitch.Taps();
    private boolean pressed, held;
    private final QuickSwitch.Taps muteTaps = new QuickSwitch.Taps();
    private final Runnable mute = this::muteOnce;
    private void muteOnce() {
        muteTaps.reset();
        RemoteKeys.launch(service, "mute");
    }
    HomeGesture(InputKeyService service) { this.service = service; }
    private void home() {
        taps.reset();
        if (!service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)) {
            service.startActivity(new Intent(service, MainActivity.class).setAction(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
    }
    private void hold() {
        held = true;
        taps.reset();
        service.startActivity(new Intent(service, QuickSettingsActivity.class)
                .putExtra("switcher", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
    private final Runnable single = this::home, longPress = this::hold;

    boolean handle(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_VOLUME_MUTE && TvExperience.active(service, TvExperience.MUTE)) {
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
                handler.removeCallbacks(mute);
                if (muteTaps.tap(event.getEventTime(), false)) {
                    try {
                        service.startActivity(ControlWidgets.bluetooth(service).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    } catch (android.content.ActivityNotFoundException | SecurityException ignored) { }
                } else handler.postDelayed(mute, QuickSwitch.GAP);
            }
            return true;
        }
        if (event.getKeyCode() == KeyEvent.KEYCODE_MENU && QuickSwitch.enabled(service, QuickSwitch.HOLD)) {
            QuickSettingsActivity.pressMenu(service, event);
            return true;
        }
        if (event.getKeyCode() != KeyEvent.KEYCODE_HOME) return false;
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (event.getRepeatCount() != 0) return pressed;
            if (!QuickSwitch.enabled(service, QuickSwitch.DOUBLE) && !QuickSwitch.enabled(service, QuickSwitch.HOLD)) return false;
            pressed = true;
            held = false;
            handler.removeCallbacks(single);
            if (QuickSwitch.enabled(service, QuickSwitch.HOLD))
                handler.postDelayed(longPress, 500);
            return true;
        }
        if (!pressed || event.getAction() != KeyEvent.ACTION_UP) return false;
        pressed = false;
        handler.removeCallbacks(longPress);
        if (event.isCanceled() || held) taps.reset();
        else if (!QuickSwitch.enabled(service, QuickSwitch.DOUBLE)) home();
        else if (taps.tap(event.getEventTime(), MainActivity.inFront)) {
            if (!QuickSwitch.previous(service, taps.fromHome)) home();
        } else handler.postDelayed(single, QuickSwitch.GAP);
        return true;
    }
    void close() {
        handler.removeCallbacksAndMessages(null);
        pressed = false;
        muteTaps.reset();
        taps.reset();
    }
}
