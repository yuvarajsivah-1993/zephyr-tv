package com.gathin.tvhome;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.media.AudioManager;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;

/**
 * The panel the remote's Settings button (HomeKeyService, {@code settings_key_panel}) and Home's Settings pill
 * open: a control centre of glass tiles down the right over a frosted screen. Opened from Home the frost is
 * Home's own ({@link #frost}); over another app it is a dim veil, the app's picture being out of reach.
 * Translucent and in a task of its own, so the app behind keeps running and Back returns to it. Pressing
 * Settings again closes the panel. What Home already shows outside (the recent apps island, the Wi-Fi pill)
 * is not repeated here.
 */
public final class QuickSettingsActivity extends Activity {
    /** Set by Home: opened over Home, so the frost below can show. */
    static final String EXTRA_OVER_HOME = "over_home";
    /** Home's current frosted backdrop (a small blurred bitmap, drawn stretched); null before Home made one. */
    static volatile Bitmap frost;

    private static final int GAP = 12, COLUMN = 140;
    private float density;
    /** Bring the volume bar and the Mute switch up to date; null until they are built. */
    private Runnable showVolume, showMute;
    /** Volume and mute changes from anywhere (the remote's own keys included) while the panel is open. */
    private final android.content.BroadcastReceiver volumeChanges = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context context, Intent intent) {
            if (showVolume != null) showVolume.run();
            if (showMute != null) showMute.run();
        }
    };
    private AudioManager audio;
    private Thread widgetLoader;
    private TextView statusLine;
    private TextView timerLabel;
    private final Runnable updateTimer = new Runnable() {
        @Override public void run() {
            if (timerLabel == null) return;
            timerLabel.removeCallbacks(this);
            timerLabel.setText(sleepLabel());
            long next = SleepTimer.nextLabelChange();
            if (next > 0) timerLabel.postDelayed(this, next);
        }
    };
    private final android.media.AudioDeviceCallback routes = new android.media.AudioDeviceCallback() {
        @Override public void onAudioDevicesAdded(android.media.AudioDeviceInfo[] devices) { refreshStatus(); }
        @Override public void onAudioDevicesRemoved(android.media.AudioDeviceInfo[] devices) { refreshStatus(); }
    };

    private void refreshStatus() {
        if (statusLine != null) statusLine.setText(ControlWidgets.status(this));
    }

    private NavigationTone tone;

    @Override
    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(LauncherLocale.wrap(base));   // locale
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_quick_settings);
        density = getResources().getDisplayMetrics().density;
        audio = getSystemService(AudioManager.class);
        tone = new NavigationTone(this);
        LinearLayout panel = findViewById(R.id.panel);
        if (getResources().getBoolean(R.bool.rtl_menu_bar)) {
            FrameLayout.LayoutParams position = (FrameLayout.LayoutParams) panel.getLayoutParams();
            position.gravity = Gravity.TOP | Gravity.LEFT;
            int inset = position.getMarginEnd();
            position.setMarginEnd(0);
            position.setMargins(inset, position.topMargin, 0, position.bottomMargin);
            panel.setLayoutParams(position);
        }
        ImageView backdrop = findViewById(R.id.backdrop);
        View veil = findViewById(R.id.veil);
        Bitmap behind = frost;
        boolean overHome = getIntent().getBooleanExtra(EXTRA_OVER_HOME, false) || MainActivity.homeVisible;
        if (overHome && behind != null) {
            android.graphics.drawable.BitmapDrawable soft =
                    new android.graphics.drawable.BitmapDrawable(getResources(), behind);
            soft.setFilterBitmap(true);
            backdrop.setImageDrawable(soft);
        } else {
            backdrop.setVisibility(View.GONE);
            veil.setBackgroundColor(0x99000000);
        }
        if (BuildConfig.ONEPLUS_TV && getIntent().getBooleanExtra("switcher", false)) buildSwitcher(panel);
        else {
            build(panel);
            if (BuildConfig.ONEPLUS_TV) {
                FrameLayout host = findViewById(R.id.scrim);
                FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) panel.getLayoutParams();
                host.removeView(panel);
                android.widget.ScrollView scroll = new android.widget.ScrollView(this);
                scroll.setVerticalScrollBarEnabled(false);
                scroll.setClipToPadding(false);
                scroll.addView(panel, new FrameLayout.LayoutParams(-2, -2));
                params.topMargin = dp(14);
                params.bottomMargin = dp(12);
                host.addView(scroll, params);
                panel.requestFocus();
            }
        }

        Config config = Config.load(this);
        if (config.animations && !config.reducedMotion) {
            for (View layer : new View[]{backdrop, veil}) {
                layer.setAlpha(0f);
                layer.animate().alpha(1f).setDuration(220).start();
            }
            panel.setAlpha(0f);
            panel.setTranslationX(28f * density);
            panel.animate().alpha(1f).translationX(0f).setDuration(260)
                    .setInterpolator(new DecelerateInterpolator(2f)).start();
        }
        findViewById(R.id.scrim).setOnClickListener(v -> finish());
    }

    // Starting this no-history activity twice pauses it before the second intent arrives.
    // Resolve the pair at the source so only one window is ever launched.
    private static final android.os.Handler MENU = new android.os.Handler(android.os.Looper.getMainLooper());
    private static long menuTime;
    private static Runnable pendingMenu;

    static void pressMenu(android.content.Context context, KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_UP || event.isCanceled()) return;
        android.content.Context app = context.getApplicationContext();
        boolean enabled = QuickSwitch.enabled(app, QuickSwitch.HOLD);
        boolean pair = TvExperience.menuPair(menuTime, event.getEventTime(), enabled);
        if (pendingMenu != null) MENU.removeCallbacks(pendingMenu);
        menuTime = event.getEventTime();
        pendingMenu = () -> {
            menuTime = 0;
            pendingMenu = null;
            try {
                app.startActivity(new Intent(app, QuickSettingsActivity.class)
                        .putExtra("switcher", pair).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (ActivityNotFoundException | SecurityException ignored) { }
        };
        if (!enabled || pair) pendingMenu.run();
        else MENU.postDelayed(pendingMenu, 350);
    }

    private void buildSwitcher(LinearLayout panel) {
        if (panel.getParent() instanceof android.widget.ScrollView) {
            android.widget.ScrollView scroll = (android.widget.ScrollView) panel.getParent();
            scroll.removeView(panel);
            FrameLayout host = findViewById(R.id.scrim);
            host.removeView(scroll);
            host.addView(panel, new FrameLayout.LayoutParams(-2, -2));
        }
        FrameLayout.LayoutParams position = (FrameLayout.LayoutParams) panel.getLayoutParams();
        position.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        position.setMarginEnd(0);
        position.bottomMargin = dp(42);
        panel.setLayoutParams(position);
        panel.setBackground(rounded(0xEB141C29, 0x50FFFFFF, dp(28)));
        panel.setPadding(dp(14), dp(14), dp(14), dp(14));
        panel.setOrientation(LinearLayout.HORIZONTAL);
        java.util.List<String> apps = QuickSwitch.recent(this);
        if (apps.isEmpty()) panel.addView(text(getString(R.string.switch_empty), 16));
        for (String pkg : apps) {
            try {
                android.content.pm.ApplicationInfo info = getPackageManager().getApplicationInfo(pkg, 0);
                LinearLayout button = new LinearLayout(this);
                button.setOrientation(LinearLayout.VERTICAL);
                button.setGravity(Gravity.CENTER);
                button.setFocusable(true);
                button.setBackground(glass(dp(18)));
                ImageView icon = new ImageView(this);
                icon.setImageDrawable(info.loadIcon(getPackageManager()));
                button.addView(icon, new LinearLayout.LayoutParams(dp(42), dp(42)));
                TextView name = text(info.loadLabel(getPackageManager()), 14);
                name.setSingleLine();
                name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                name.setPadding(dp(6), dp(6), dp(6), 0);
                button.addView(name);
                button.setOnClickListener(v -> {
                    if (!QuickSwitch.open(this, pkg)) Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
                    finish();
                });
                panel.addView(button, size(134, 96, 4));
            } catch (android.content.pm.PackageManager.NameNotFoundException ignored) { }
        }
        if (!apps.isEmpty() && panel.getChildCount() > 0)
            panel.getChildAt(!MainActivity.homeVisible && panel.getChildCount() > 1 ? 1 : 0).requestFocus();
        QuietDialog.quietClicks(panel, this);
    }

    private void build(LinearLayout panel) {
        TextClock time = new TextClock(this);
        time.setTextColor(Color.WHITE);
        time.setTextSize(20);
        time.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        time.setPadding(dp(2), 0, 0, dp(14));   // level with the tiles' left edge
        panel.addView(time);
        if (BuildConfig.ONEPLUS_TV) {
            time.setPadding(dp(2), 0, 0, 0);
            statusLine = text("", 12);
            statusLine.setTextColor(0xFFDFE9F5);
            statusLine.setPadding(dp(2), 0, 0, dp(9));
            panel.addView(statusLine);
            refreshStatus();
        }

        // Like a phone's control centre: switches that act at once, not shortcuts into Settings. A square of
        // round switches beside the memory tile, the HDMI inputs, the volume, then the two settings links.
        LinearLayout top = row(panel);
        GridLayoutLike square = new GridLayoutLike();
        // No Bluetooth switch: this TV's remote is Bluetooth, and one OK on the switch cut the remote off.
        square.add(muteSwitch());
        square.add(round(R.drawable.ic_music_note, getText(R.string.quick_navigation_sounds), 0xFF34C759,
                HomeCollections.navigationSounds(this), v -> {
                    if (TvExperience.active(this, TvExperience.CINEMA)) {
                        Toast.makeText(this, "Cinema mode keeps navigation quiet", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    boolean on = !HomeCollections.navigationSounds(this);
                    HomeCollections.setNavigationSounds(this, on);
                    v.setActivated(on);
                    say(R.string.quick_navigation_sounds, on);
                }));
        square.add(round(R.drawable.ic_clock, getText(R.string.quick_screensaver), 0, false,
                v -> launch(new Intent(this, ClockActivity.class))));
        square.add(round(R.drawable.ic_apps, getText(R.string.quick_apps), 0, false,
                v -> launch(SystemSettings.intent(this, Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS))));
        LinearLayout box = square.build();
        top.addView(box, size(COLUMN, COLUMN, GAP));
        View memory = memoryTile();
        top.addView(memory, size(COLUMN, COLUMN, 0));

        // The sleep timer steps through its times on OK; Power is the restart / power off menu.
        if (SleepTimer.available()) {
            LinearLayout timers = row(panel);
            TextView[] timerValue = new TextView[1];
            View timer = tile(R.drawable.ic_clock, getText(R.string.quick_sleep_timer), false, () -> {
                if (BuildConfig.ONEPLUS_TV) {
                    timerChoices();
                    return;
                }
                SleepTimer.set(SleepTimer.next());
                timerValue[0].setText(sleepLabel());
            });
            timerValue[0] = text(sleepLabel(), 12);
            timerLabel = timerValue[0];
            timerValue[0].setAlpha(0.8f);
            timerValue[0].setPadding(dp(8), 0, 0, 0);
            ((LinearLayout) timer).addView(timerValue[0]);
            timers.addView(timer, size(COLUMN, 56, GAP));
            timers.addView(tile(R.drawable.ic_power, getText(R.string.quick_power), false, () -> {
                finish();
                if (InputKeyService.running != null) {
                    InputKeyService.running.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_POWER_DIALOG);
                } else if (HomeKeyService.running != null) {
                    HomeKeyService.running.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_POWER_DIALOG);
                }
            }), size(COLUMN, 56, 0));
        }

        // Inputs sit in Home's top bar; this row is the shows to pick up again.
        if (BuildConfig.ONEPLUS_TV) {
            LinearLayout media = row(panel);
            media.addView(tile(R.drawable.ic_watch_history, "Continue", false,
                    () -> launch(home(MainActivity.ACTION_CONTINUE_WATCHING))), size(COLUMN, 56, GAP));
            media.addView(tile(R.drawable.ic_apps, getText(R.string.switch_title), false, () -> {
                panel.removeAllViews();
                buildSwitcher(panel);
            }), size(COLUMN, 56, 0));
        } else panel.addView(tile(R.drawable.ic_watch_history, getText(R.string.tv_continue_title), false,
                () -> launch(home(MainActivity.ACTION_CONTINUE_WATCHING))), rowSize(2 * COLUMN + GAP, 56));

        if (audio != null) panel.addView(volume(), rowSize(2 * COLUMN + GAP, 56));

        if (BuildConfig.ONEPLUS_TV) {
            Intent cast = getPackageManager().getLeanbackLaunchIntentForPackage("local.castroom.tv");
            Intent live = getPackageManager().getLeanbackLaunchIntentForPackage("com.jiotvz.exo");
            if (cast != null || live != null) {
                LinearLayout shortcuts = row(panel);
                int width = cast != null && live != null ? COLUMN : 2 * COLUMN + GAP;
                if (cast != null) shortcuts.addView(tile(R.drawable.ic_cast, "Castroom", false,
                        () -> launch(cast)), size(width, 44, live == null ? 0 : GAP));
                if (live != null) shortcuts.addView(tile(R.drawable.ic_livetv, "JioTV+", false,
                        () -> launch(live)), size(width, 44, 0));
            }
            LinearLayout extra = row(panel);
            extra.addView(tile(R.drawable.ic_livetv, TvExperience.active(this, TvExperience.CINEMA)
                    ? "Cinema on" : "Cinema", false, () -> {
                boolean on = !TvExperience.active(this, TvExperience.CINEMA);
                TvExperience.cinema(this, on);
                Toast.makeText(this, on ? "Cinema on · Quiet Home" : "Cinema off", Toast.LENGTH_SHORT).show();
                finish();
            }), size(COLUMN, 44, GAP));
            View devices = tile(R.drawable.ic_input, "Devices", false, this::devices);
            devices.setOnLongClickListener(v -> {
                launch(ControlWidgets.bluetooth(this));
                return true;
            });
            extra.addView(devices, size(COLUMN, 44, 0));
            if (TvExperience.active(this, TvExperience.WIDGET) && !TvExperience.active(this, TvExperience.CINEMA))
                loadResume(panel);
        }
        LinearLayout links = row(panel);
        links.addView(tile(R.drawable.ic_settings, getText(R.string.quick_tv_settings), false,
                () -> launch(SystemSettings.intent(this, Settings.ACTION_SETTINGS))), size(COLUMN, 48, GAP));
        // Through Home, so it rebuilds with the new choices when Launcher settings closes.
        links.addView(tile(R.drawable.ic_home_settings, getText(R.string.quick_launcher), false,
                () -> launch(home(MainActivity.ACTION_LAUNCHER_SETTINGS))), size(COLUMN, 48, 0));
        if (BuildConfig.ONEPLUS_TV) {
            for (int i = 0; i < panel.getChildCount(); i++) {
                View v = panel.getChildAt(i);
                if (v.getLayoutParams() instanceof LinearLayout.LayoutParams) {
                    LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) v.getLayoutParams();
                    if (lp.bottomMargin > 0) lp.bottomMargin = dp(8);
                }
            }
        }
        box.getChildAt(0).requestFocus();
        QuietDialog.quietClicks(panel, this);
    }

    private void loadResume(LinearLayout panel) {
        widgetLoader = new Thread(() -> {
            TvHomeCards.Card card = ControlWidgets.resume(this);
            if (Thread.currentThread().isInterrupted()) return;
            java.util.List<String> recent = card == null ? QuickSwitch.recent(this) : java.util.Collections.emptyList();
            if (card == null && recent.isEmpty()) return;
            String last = card == null ? recent.get(0) : null;
            String label = card == null ? TvHomeCards.appName(this, last) : null;
            if (card == null && label.isEmpty()) return;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || panel.getOrientation() != LinearLayout.VERTICAL) return;
                String caption = card == null ? "Return to " + label : "▶  " + card.title + "   ·   " + TvExperience.minutesLeft(card.position, card.duration) + " min left";
                TextView resume = text(caption, 14);
                resume.setSingleLine();
                resume.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
                resume.setGravity(Gravity.CENTER_VERTICAL);
                resume.setPadding(dp(12), 0, dp(12), 0);
                resume.setFocusable(true);
                resume.setBackground(glass(dp(16)));
                resume.setOnClickListener(v -> {
                    if (card != null) launch(card.open);
                    else if (QuickSwitch.open(this, last)) finish();
                    else Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
                });
                if (card != null) resume.setOnLongClickListener(v -> {
                    TvPreviewSettings.hideWatchCards(this, java.util.Collections.singleton(card.watchIdentity));
                    panel.removeView(resume);
                    return true;
                });
                // Keep the settings links on screen when the optional resume row arrives.
                for (int i = 0; i < panel.getChildCount(); i++) {
                    View item = panel.getChildAt(i);
                    if (!(item.getLayoutParams() instanceof LinearLayout.LayoutParams)) continue;
                    LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) item.getLayoutParams();
                    if (lp.bottomMargin > 0) lp.bottomMargin = dp(5);
                    if (lp.height == dp(56)) lp.height = dp(46);
                    if (item instanceof LinearLayout) {
                        LinearLayout row = (LinearLayout) item;
                        for (int n = 0; n < row.getChildCount(); n++) {
                            View child = row.getChildAt(n);
                            if (child.getLayoutParams().height == dp(56)) child.getLayoutParams().height = dp(46);
                        }
                    }
                }
                panel.addView(resume, 2, rowSize(COLUMN * 2 + GAP, 36));
            });
        }, "ControlResume");
        widgetLoader.start();
    }

    private void devices() {
        String[] choices = {"Bluetooth · Pair device", "Sound output", "Picture", "Network", "Inputs", "Paired devices · TV settings"};
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle("Devices and connections")
                .setItems(choices, (d, which) -> {
                    switch (which) {
                        case 0: launch(ControlWidgets.bluetooth(this)); break;
                        case 1: launch(SystemSettings.intent(this, Settings.ACTION_SOUND_SETTINGS)); break;
                        case 2: launch(SystemSettings.intent(this, "com.android.settings.PICTURE_SETTINGS")); break;
                        case 3: launch(SystemSettings.intent(this, Settings.ACTION_WIFI_SETTINGS)); break;
                        case 4: launch(home(MainActivity.ACTION_VIEW_INPUTS)); break;
                        case 5: launch(SystemSettings.intent(this, Settings.ACTION_SETTINGS)); break;
                        default: break;
                    }
                }).show();
    }

    private void timerChoices() {
        int left = SleepTimer.minutesLeft();
        String[] options = {"Off", "15 minutes", "30 minutes", "45 minutes", "60 minutes", "90 minutes",
                "Choose a time", left > 0 ? "Extend by 15 minutes" : "120 minutes", "1 minute",
                getString(R.string.sleep_media)};
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle("Sleep timer · " + sleepLabel())
                .setItems(options, (dialog, index) -> {
                    if (index == 9) {
                        new android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                                .setTitle(R.string.sleep_media).setMessage(R.string.sleep_media_help)
                                .setNegativeButton(android.R.string.cancel, null)
                                .setPositiveButton(android.R.string.ok, (prompt, button) -> {
                                    if (!SleepTimer.afterMedia(this))
                                        Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
                                    updateTimer.run();
                                }).show();
                    } else if (index == 6) {
                        java.util.Calendar cal = java.util.Calendar.getInstance();
                        new android.app.TimePickerDialog(this, (picker, hour, minute) -> {
                            java.util.Calendar now = java.util.Calendar.getInstance();
                            int current = now.get(java.util.Calendar.HOUR_OF_DAY) * 60 + now.get(java.util.Calendar.MINUTE);
                            SleepTimer.setAt(TvExperience.until(current, hour * 60 + minute), now.get(java.util.Calendar.SECOND));
                            updateTimer.run();
                        }, cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE), true).show();
                    } else {
                        SleepTimer.set(TvExperience.timerChoice(index, SleepTimer.minutesLeft()));
                        updateTimer.run();
                    }
                }).show();
    }

    /** "Off", or the minutes left on the sleep timer. */
    private String sleepLabel() {
        int left = SleepTimer.minutesLeft();
        if (left == 0 && SleepTimer.watchingMedia()) return getString(R.string.media_armed);
        return left == 0 ? getString(R.string.off) : getString(R.string.quick_minutes, left);
    }

    /** Four round switches in a glass square, two by two. */
    private final class GridLayoutLike {
        private final java.util.List<View> items = new java.util.ArrayList<>();

        void add(View item) {
            items.add(item);
        }

        LinearLayout build() {
            LinearLayout square = new LinearLayout(QuickSettingsActivity.this);
            square.setOrientation(LinearLayout.VERTICAL);
            square.setGravity(Gravity.CENTER);
            square.setBackground(rounded(0x2EFFFFFF, 0x38FFFFFF, dp(26)));
            for (int i = 0; i < items.size(); i += 2) {
                LinearLayout pair = new LinearLayout(QuickSettingsActivity.this);
                pair.setGravity(Gravity.CENTER);
                for (int j = i; j < Math.min(i + 2, items.size()); j++) {
                    LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(dp(52), dp(52));
                    cell.setMargins(dp(7), dp(7), dp(7), dp(7));
                    pair.addView(items.get(j), cell);
                }
                square.addView(pair);
            }
            return square;
        }
    }

    /** Mutes and unmutes the TV, orange while muted. */
    private View muteSwitch() {
        boolean muted = audio != null && audio.isStreamMute(AudioManager.STREAM_MUSIC);
        View[] button = new View[1];
        button[0] = round(muted ? R.drawable.ic_volume_off : R.drawable.ic_volume, getText(R.string.quick_mute),
                0xFFFF9F0A, muted, v -> {
                    if (audio == null) return;
                    audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0);
                    showMute.run();
                    say(R.string.quick_mute, audio.isStreamMute(AudioManager.STREAM_MUSIC));
                });
        showMute = () -> {
            boolean now = audio != null && audio.isStreamMute(AudioManager.STREAM_MUSIC);
            button[0].setActivated(now);
            ((ImageView) ((ViewGroup) button[0]).getChildAt(0)).setImageResource(now ? R.drawable.ic_volume_off
                    : R.drawable.ic_volume);
        };
        return button[0];
    }

    /**
     * Free memory now and, on OK, ends the apps sitting in the background (not the one playing, not Home),
     * then says how much came back.
     */
    private View memoryTile() {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setFocusable(true);
        tile.setBackground(glass(dp(26)));
        tile.addView(icon(R.drawable.ic_memory), new LinearLayout.LayoutParams(dp(32), dp(32)));
        // Full-width lines in a vertical tile: centred text, or it sits at the left edge.
        TextView title = text(getText(R.string.quick_memory), 15);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(10), 0, 0);
        tile.addView(title);
        TextView detail = text(freeMemory(), 12);
        detail.setGravity(Gravity.CENTER);
        detail.setAlpha(0.8f);
        tile.addView(detail);
        tile.setOnClickListener(v -> {
            android.app.ActivityManager activities = getSystemService(android.app.ActivityManager.class);
            long before = availableBytes(activities);
            for (android.content.pm.ApplicationInfo app : getPackageManager().getInstalledApplications(0)) {
                if (!app.packageName.equals(getPackageName())) activities.killBackgroundProcesses(app.packageName);
            }
            long freed = Math.max(0, availableBytes(activities) - before);
            detail.setText(getString(R.string.quick_memory_freed, freed / (1024 * 1024)));
        });
        return tile;
    }

    private String freeMemory() {
        long bytes = availableBytes(getSystemService(android.app.ActivityManager.class));
        return getString(R.string.quick_memory_free, bytes / (1024f * 1024 * 1024));
    }

    private static long availableBytes(android.app.ActivityManager activities) {
        android.app.ActivityManager.MemoryInfo info = new android.app.ActivityManager.MemoryInfo();
        activities.getMemoryInfo(info);
        return info.availMem;
    }

    private void say(int what, boolean on) {
        Toast.makeText(this, getString(what) + "  ·  " + getString(on ? R.string.quick_tone_on : R.string.quick_tone_off),
                Toast.LENGTH_SHORT).show();
    }

    /** A capsule with the speaker, a level bar and the percentage; Left and Right turn the TV's volume. */
    private View volume() {
        LinearLayout slider = new LinearLayout(this);
        slider.setGravity(Gravity.CENTER_VERTICAL);
        slider.setPadding(dp(18), 0, dp(18), 0);
        slider.setFocusable(true);
        slider.setContentDescription(getText(R.string.quick_volume));
        slider.setBackground(glass(dp(28)));
        ImageView speaker = icon(R.drawable.ic_volume);
        slider.addView(speaker, new LinearLayout.LayoutParams(dp(22), dp(22)));
        FrameLayout track = new FrameLayout(this);
        GradientDrawable groove = new GradientDrawable();
        groove.setCornerRadius(dp(3));
        groove.setColor(0x47FFFFFF);
        track.setBackground(groove);
        View level = new View(this);
        GradientDrawable fill = new GradientDrawable();
        fill.setCornerRadius(dp(3));
        fill.setColor(Color.WHITE);
        level.setBackground(fill);
        level.setPivotX(0f);
        track.addView(level, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(6)));
        LinearLayout.LayoutParams trackSize = new LinearLayout.LayoutParams(0, dp(6), 1);
        trackSize.setMargins(dp(14), 0, dp(14), 0);
        slider.addView(track, trackSize);
        TextView percent = text("", 14);
        percent.setMinEms(2);
        percent.setGravity(Gravity.END);
        slider.addView(percent);
        Runnable show = () -> {
            int max = Math.max(1, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
            float share = audio.getStreamVolume(AudioManager.STREAM_MUSIC) / (float) max;
            level.setScaleX(share);
            percent.setText(Math.round(share * 100) + "%");
        };
        show.run();
        showVolume = show;
        slider.setOnFocusChangeListener((v, focused) -> {
            groove.setColor(focused ? 0x33000000 : 0x47FFFFFF);
            fill.setColor(focused ? 0xFF0B1220 : Color.WHITE);
        });
        slider.setOnKeyListener((v, code, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, code == KeyEvent.KEYCODE_DPAD_RIGHT
                    ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, 0);
            show.run();
            return true;
        });
        return slider;
    }

    /** A glass tile, white with dark ink when focused: icon then title, or icon over title when {@code tall}. */
    private View tile(int icon, CharSequence title, boolean tall, Runnable action) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(tall ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        tile.setGravity(Gravity.CENTER);
        if (!tall) tile.setGravity(Gravity.CENTER_VERTICAL);
        tile.setPadding(dp(tall ? 12 : 16), 0, dp(12), 0);
        tile.setFocusable(true);
        tile.setBackground(glass(dp(tall ? 26 : 20)));
        tile.addView(icon(icon), new LinearLayout.LayoutParams(dp(tall ? 34 : 22), dp(tall ? 34 : 22)));
        TextView name = text(title, tall ? 15 : 14);
        name.setPadding(tall ? 0 : dp(10), tall ? dp(10) : 0, 0, 0);
        if (tall) name.setGravity(Gravity.CENTER);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tile.addView(name);
        tile.setOnClickListener(v -> action.run());
        return tile;
    }

    /**
     * A round switch: glass while off, filled with {@code activeColor} while on (a plain glass action when 0),
     * a white ring and a small lift when focused, so the state stays visible under focus.
     */
    private View round(int icon, CharSequence label, int activeColor, boolean activated, View.OnClickListener click) {
        FrameLayout button = new FrameLayout(this);
        button.setFocusable(true);
        button.setContentDescription(label);
        StateListDrawable states = new StateListDrawable();
        int lit = activeColor != 0 ? activeColor : 0x59FFFFFF;
        states.addState(new int[]{android.R.attr.state_focused, android.R.attr.state_activated}, oval(lit, Color.WHITE, 3));
        states.addState(new int[]{android.R.attr.state_focused}, oval(0x4DFFFFFF, Color.WHITE, 3));
        states.addState(new int[]{android.R.attr.state_activated}, oval(lit, 0));
        states.addState(new int[0], oval(0x29FFFFFF, 0x33FFFFFF));
        button.setBackground(states);
        button.setActivated(activated);
        ImageView glyph = new ImageView(this);
        glyph.setImageResource(icon);
        glyph.setImageTintList(ColorStateList.valueOf(Color.WHITE));
        button.addView(glyph, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        button.setOnFocusChangeListener((v, focused) -> {
            float scale = focused ? 1.1f : 1f;
            v.animate().scaleX(scale).scaleY(scale).setDuration(120).start();
        });
        button.setOnClickListener(click);
        return button;
    }

    private ImageView icon(int resource) {
        ImageView icon = new ImageView(this);
        icon.setImageResource(resource);
        icon.setDuplicateParentStateEnabled(true);
        icon.setImageTintList(ink());
        return icon;
    }

    private TextView text(CharSequence value, float size) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        text.setDuplicateParentStateEnabled(true);
        text.setTextColor(ink());
        return text;
    }

    /** White on glass, dark on the white of a focused tile. */
    private ColorStateList ink() {
        return new ColorStateList(new int[][]{{android.R.attr.state_focused}, {}}, new int[]{0xFF0B1220, Color.WHITE});
    }

    private StateListDrawable glass(int radius) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, rounded(Color.WHITE, 0, radius));
        states.addState(new int[0], rounded(0x2EFFFFFF, 0x38FFFFFF, radius));
        return states;
    }

    private GradientDrawable rounded(int fill, int stroke, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(radius);
        if (stroke != 0) shape.setStroke(dp(1), stroke);
        return shape;
    }

    private GradientDrawable oval(int fill, int stroke) {
        return oval(fill, stroke, 1);
    }

    private GradientDrawable oval(int fill, int stroke, int strokeDp) {
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.OVAL);
        shape.setColor(fill);
        if (stroke != 0) shape.setStroke(dp(strokeDp), stroke);
        return shape;
    }

    private LinearLayout row(LinearLayout panel) {
        LinearLayout row = new LinearLayout(this);
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        place.bottomMargin = dp(GAP);
        panel.addView(row, place);
        return row;
    }

    private LinearLayout.LayoutParams rowSize(int widthDp, int heightDp) {
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(dp(widthDp), dp(heightDp));
        place.bottomMargin = dp(GAP);
        return place;
    }

    private LinearLayout.LayoutParams size(int widthDp, int heightDp, int endGapDp) {
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(widthDp), dp(heightDp));
        size.setMarginEnd(dp(endGapDp));
        return size;
    }

    private Intent home(String action) {
        return new Intent(this, MainActivity.class).setAction(action);
    }

    private void launch(Intent target) {
        if (target != null) {
            try {
                startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                if (BuildConfig.ONEPLUS_TV && Intent.ACTION_VIEW.equals(target.getAction())
                        && QuickSwitch.eligible(target.getPackage())) LastOpened.record(this, target.getPackage());
            } catch (ActivityNotFoundException | SecurityException e) {
                Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
            }
        }
        finish();
    }

    private int dp(float value) {
        return Math.round(value * density);
    }

    /** Moves between tiles with the launcher's tap (or silently), not the system click; see NavigationTone.move. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (BuildConfig.ONEPLUS_TV && (event.getKeyCode() == KeyEvent.KEYCODE_MENU
                || event.getKeyCode() == KeyEvent.KEYCODE_SETTINGS)) {
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled())
                finish();
            return true;
        }
        onUserInteraction();
        if (getWindow().superDispatchKeyEvent(event)) return true;
        if (NavigationTone.move(getWindow(), event, tone, this)) return true;
        return event.dispatch(this, getWindow().getDecorView().getKeyDispatcherState(), this);
    }

    @Override
    protected void onStart() {
        super.onStart();
        android.content.IntentFilter filter = new android.content.IntentFilter("android.media.VOLUME_CHANGED_ACTION");
        filter.addAction("android.media.STREAM_MUTE_CHANGED_ACTION");
        registerReceiver(volumeChanges, filter);
        if (BuildConfig.ONEPLUS_TV) SleepTimer.watchLabel(updateTimer);
        updateTimer.run();
        if (audio != null && statusLine != null) audio.registerAudioDeviceCallback(routes, null);
        // Anything changed between building the panel and now.
        if (showVolume != null) showVolume.run();
        if (showMute != null) showMute.run();
    }

    @Override
    protected void onStop() {
        super.onStop();
        unregisterReceiver(volumeChanges);
        if (BuildConfig.ONEPLUS_TV) SleepTimer.forgetLabel(updateTimer);
        if (timerLabel != null) timerLabel.removeCallbacks(updateTimer);
        if (audio != null && statusLine != null) audio.unregisterAudioDeviceCallback(routes);
        if (widgetLoader != null) widgetLoader.interrupt();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (tone != null) tone.close();
    }

    /** Settings pressed again while the panel is up. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        finish();
    }

    /** Anything else taking the screen (Home, an app, a screensaver) closes the panel. */
    @Override
    @SuppressWarnings("deprecation")
    protected void onPause() {
        super.onPause();
        finish();
        overridePendingTransition(0, 0);
    }
}
