package com.gathin.tvhome;

import android.content.Context;
import android.content.Intent;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.view.InputDevice;
import java.util.Set;

/** Read on demand. Never infer a remote's battery from the TV's power supply. */
final class ControlWidgets {
    static String status(Context c) {
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        NetworkCapabilities net = cm == null ? null : cm.getNetworkCapabilities(cm.getActiveNetwork());
        String network = net == null ? "Offline" : net.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                ? "Wi-Fi" : net.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ? "Ethernet" : "Online";
        String route = audioLabel(c);
        int battery = remoteBattery();
        return network + "   ·   " + route + (battery < 0 ? "" : "   ·   Remote " + battery + "%");
    }

    static String audioLabel(Context c) {
        AudioManager manager = c.getSystemService(AudioManager.class);
        if (manager == null) return "Audio unavailable";
        String route = "TV audio";
        for (AudioDeviceInfo device : manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            int type = device.getType();
            if (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || type == AudioDeviceInfo.TYPE_BLE_HEADSET
                    || type == AudioDeviceInfo.TYPE_HEARING_AID) return "Bluetooth audio";
            if (type == AudioDeviceInfo.TYPE_WIRED_HEADSET || type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                    || type == AudioDeviceInfo.TYPE_USB_HEADSET) route = "Headphones";
        }
        return route;
    }

    private static int remoteBattery() {
        if (Build.VERSION.SDK_INT < 31) return -1;
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (d == null || d.isVirtual() || !d.isExternal() || !d.supportsSource(InputDevice.SOURCE_DPAD)
                    || d.supportsSource(InputDevice.SOURCE_GAMEPAD)) continue;
            android.hardware.BatteryState state = d.getBatteryState();
            float capacity = state.getCapacity();
            if (state.isPresent() && Float.isFinite(capacity) && capacity >= 0 && capacity <= 1)
                return TvExperience.battery(Math.round(100 * capacity));
        }
        return -1;
    }

    static Intent bluetooth(Context c) {
        Intent direct = new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS);
        return direct.resolveActivity(c.getPackageManager()) != null ? direct
                : SystemSettings.intent(c, "com.google.android.intent.action.CONNECT_INPUT");
    }

    static TvHomeCards.Card resume(Context c) {
        if (!TvHomeCards.allowed(c)) return null;
        Set<String> hidden = TvPreviewSettings.hiddenWatchCards(c);
        long cleared = TvPreviewSettings.watchClearedAt(c);
        return selectResume(TvHomeCards.read(c, true), hidden, cleared);
    }

    static TvHomeCards.Card selectResume(Iterable<TvHomeCards.Card> cards, Set<String> hidden, long cleared) {
        TvHomeCards.Card newest = null;
        for (TvHomeCards.Card card : cards) {
            if (TvWatchHistory.hidden(hidden.contains(card.watchIdentity), cleared, card.recency)
                    || TvExperience.minutesLeft(card.position, card.duration) == 0) continue;
            if (newest == null || card.recency > newest.recency) newest = card;
        }
        return newest;
    }
}
