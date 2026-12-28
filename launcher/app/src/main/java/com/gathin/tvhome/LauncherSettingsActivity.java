package com.gathin.tvhome;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

/**
 * Launcher settings over Home's frost: grouped glass cards like a phone's Settings, one line per choice. A few
 * options sit inline as buttons, on/off as a switch, longer lists open a picker. Only what works on this launcher
 * is here; the TV's own settings live in the control centre. Home rebuilds with the changes when it next shows.
 */
public final class LauncherSettingsActivity extends Activity {
    @Override
    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(LauncherLocale.wrap(base));   // locale
    }

    /** Read by Home after these settings close; reorder now starts from a tile's Hold OK menu instead. */
    static final String EXTRA_REORDER = "com.gathin.tvhome.extra.REORDER_FROM_SETTINGS";
    private static final int[] DOCK_OPACITIES = {100, 70, 50, 30};
    private static final String[] CLOCK_FORMATS = {"system", "12", "24"};

    private SharedPreferences choices;
    private Config config;
    private float density;
    private LinearLayout content;
    /** Re-run after any change so values, switches and selected buttons show the saved state. */
    private final List<Runnable> refreshers = new ArrayList<>();
    private boolean loadingPreviewSources;
    private View firstFocus;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        choices = getSharedPreferences(Config.SETTINGS_NAME, MODE_PRIVATE);
        // Rows below the dock pushed the dock up over the featured banner; the rows stay one press below instead.
        if (choices.contains(Config.ROWS_BELOW_DOCK_KEY)) {
            choices.edit().remove(Config.ROWS_BELOW_DOCK_KEY).apply();
            changed();
        }
        config = Config.load(this);
        density = getResources().getDisplayMetrics().density;
        setContentView(frame());
        build();
        refresh();
        if (firstFocus != null) firstFocus.requestFocus();
        if (config.animations && !config.reducedMotion) {
            content.setAlpha(0f);
            content.setTranslationY(16 * density);
            content.animate().alpha(1f).translationY(0f).setDuration(260)
                    .setInterpolator(new DecelerateInterpolator(2f)).start();
        }
    }

    /** Home's frost (or plain dark) behind a centred, scrolling column. */
    private View frame() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF0A0E16);
        Bitmap frost = QuickSettingsActivity.frost;
        if (frost != null) {
            ImageView backdrop = new ImageView(this);
            BitmapDrawable soft = new BitmapDrawable(getResources(), frost);
            soft.setFilterBitmap(true);
            backdrop.setImageDrawable(soft);
            backdrop.setScaleType(ImageView.ScaleType.FIT_XY);
            root.addView(backdrop, new FrameLayout.LayoutParams(-1, -1));
        }
        View veil = new View(this);
        veil.setBackgroundColor(0x8C05080D);
        root.addView(veil, new FrameLayout.LayoutParams(-1, -1));
        ScrollView scroller = new ScrollView(this);
        scroller.setVerticalScrollBarEnabled(false);
        scroller.setClipToPadding(false);
        scroller.setPadding(0, dp(44), 0, dp(56));
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        scroller.addView(content, new FrameLayout.LayoutParams(dp(640), -2, Gravity.CENTER_HORIZONTAL));
        root.addView(scroller, new FrameLayout.LayoutParams(-1, -1));
        if (getResources().getBoolean(R.bool.rtl_menu_bar)) root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        return root;
    }

    private boolean cinemaLocksHome() {
        if (!TvExperience.active(this, TvExperience.CINEMA)) return false;
        android.widget.Toast.makeText(this, "Turn off Cinema mode first", android.widget.Toast.LENGTH_SHORT).show();
        return true;
    }

    private void build() {
        TextView title = text(getText(R.string.launcher_settings), 30, Color.WHITE);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setPadding(dp(8), 0, 0, dp(4));
        content.addView(title);
        TextView hint = text(getText(R.string.settings_apply_hint), 14, 0x99FFFFFF);
        hint.setPadding(dp(8), 0, 0, dp(10));
        content.addView(hint);

        LinearLayout home = section(R.string.settings_section_home);
        if (BuildConfig.ONEPLUS_TV) {
            segmentRow(home, "Home layout", new CharSequence[]{"Minimal", "Entertainment", "Dashboard"},
                    () -> choices.getInt(TvExperience.LAYOUT, -1), which -> {
                        if (cinemaLocksHome()) return;
                        choices.edit().putInt(TvExperience.LAYOUT, which)
                                .putBoolean(TvExperience.WIDGET, which != 0).apply();
                        TvPreviewSettings.setFeatured(this, which == 1);
                        RecentIsland.setEnabled(this, which == 2);
                    });
            switchRow(home, "Cinema mode", () -> TvExperience.active(this, TvExperience.CINEMA),
                    on -> TvExperience.cinema(this, on));
            switchRow(home, "Resume widget in controls", () -> TvExperience.active(this, TvExperience.WIDGET),
                    on -> choices.edit().putBoolean(TvExperience.WIDGET, on).remove(TvExperience.LAYOUT).apply());
            switchRow(home, getText(R.string.settings_featured_banner),
                    () -> TvPreviewSettings.featured(this), on -> {
                        if (cinemaLocksHome()) return;
                        choices.edit().remove(TvExperience.LAYOUT).apply();
                        TvPreviewSettings.setFeatured(this, on);
                    });
        } else {
            segmentRow(home, getText(R.string.settings_featured_banner),
                    new CharSequence[]{getText(R.string.settings_banner_focused), getText(R.string.settings_banner_all),
                            getText(R.string.off)},
                    () -> !TvPreviewSettings.featured(this) ? 2 : TvPreviewSettings.followsDock(this) ? 0 : 1,
                    which -> {
                        TvPreviewSettings.setFeatured(this, which != 2);
                        if (which != 2) TvPreviewSettings.setFollowsDock(this, which == 0);
                    });
        }
        int sourcesStart = home.getChildCount();
        pickerRow(home, getText(R.string.tv_preview_sources), () -> {
            java.util.Set<String> sources = TvPreviewSettings.sources(this);
            return sources == null ? getString(R.string.tv_preview_default_sources)
                    : getString(R.string.tv_preview_source_count, sources.size());
        }, this::showPreviewSources);
        // Hide the picker together with its leading divider. Keep the saved selection.
        int sourcesEnd = home.getChildCount();
        refreshers.add(() -> {
            int visibility = TvPreviewSettings.featured(this) ? View.VISIBLE : View.GONE;
            for (int i = sourcesStart; i < sourcesEnd; i++) home.getChildAt(i).setVisibility(visibility);
        });
        switchRow(home, getText(R.string.settings_island), () -> RecentIsland.enabled(this),
                on -> {
                    if (cinemaLocksHome()) return;
                    if (BuildConfig.ONEPLUS_TV) choices.edit().remove(TvExperience.LAYOUT).apply();
                    RecentIsland.setEnabled(this, on);
                });
        segmentRow(home, getText(R.string.settings_dock_glass),
                new CharSequence[]{"100%", "70%", "50%", "30%"},
                () -> indexOf(DOCK_OPACITIES, choices.getInt(Config.DOCK_OPACITY_KEY, config.dockOpacity)),
                which -> choices.edit().putInt(Config.DOCK_OPACITY_KEY, DOCK_OPACITIES[which]).apply());
        if (!wallpapers().isEmpty()) {
            pickerRow(home, getText(R.string.wallpaper_label), this::wallpaperLabel, this::showWallpaperPicker);
        }

        if (BuildConfig.ONEPLUS_TV) {
            LinearLayout remote = section(R.string.shortcuts_title);
            switchRow(remote, "Double Back on Home · Last app", () -> TvExperience.active(this, TvExperience.BACK),
                    on -> choices.edit().putBoolean(TvExperience.BACK, on).apply());
            switchRow(remote, "Double Mute · Bluetooth", () -> TvExperience.active(this, TvExperience.MUTE),
                    on -> choices.edit().putBoolean(TvExperience.MUTE, on).apply());
            switchRow(remote, getText(R.string.double_home), () -> QuickSwitch.enabled(this, QuickSwitch.DOUBLE),
                    on -> choices.edit().putBoolean(QuickSwitch.DOUBLE, on).apply());
            switchRow(remote, getText(R.string.hold_home), () -> QuickSwitch.enabled(this, QuickSwitch.HOLD),
                    on -> choices.edit().putBoolean(QuickSwitch.HOLD, on).apply());
        }
        LinearLayout apps = section(R.string.settings_section_apps);
        segmentRow(apps, getText(R.string.columns_label), new CharSequence[]{"4", "5", "6", "7"},
                () -> choices.getInt("columns", config.columns) - 4,
                which -> choices.edit().putInt("columns", which + 4).apply());

        LinearLayout look = section(R.string.settings_section_clock);
        segmentRow(look, getText(R.string.settings_clock_format),
                new CharSequence[]{getText(R.string.clock_format_system), getText(R.string.clock_format_12),
                        getText(R.string.clock_format_24)},
                () -> Math.max(0, java.util.Arrays.asList(CLOCK_FORMATS)
                        .indexOf(choices.getString(Config.CLOCK_FORMAT_KEY, config.clockFormat))),
                which -> choices.edit().putString(Config.CLOCK_FORMAT_KEY, CLOCK_FORMATS[which]).apply());
        switchRow(look, getText(R.string.settings_animations),
                () -> choices.getBoolean("animations", config.animations),
                on -> choices.edit().putBoolean("animations", on).putBoolean("advanced_effects", false).apply());

        LinearLayout general = section(R.string.settings_section_general);
        if (config.openOnStartChoice) {
            pickerRow(general, getText(R.string.open_on_start_label), this::openOnStartLabel, this::showOpenOnStartPicker);
        }
        pickerRow(general, getText(R.string.home_settings), () -> "",
                () -> open(new Intent(this, HomeSettingsActivity.class)));
        actionRow(general, getText(R.string.settings_reset), this::reset);
    }

    // ---- rows ----------------------------------------------------------------------------------------------

    /** A header and a glass card the section's rows go into. */
    private LinearLayout section(int name) {
        TextView header = text(getString(name).toUpperCase(java.util.Locale.getDefault()), 12, 0x99FFFFFF);
        header.setLetterSpacing(0.12f);
        header.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        header.setPadding(dp(20), dp(22), 0, dp(8));
        content.addView(header);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(6), dp(6), dp(6), dp(6));
        card.setBackground(rounded(0x24FFFFFF, 0x2EFFFFFF, dp(24)));
        content.addView(card);
        return card;
    }

    /** A line: the title at the start, {@code end} at the end. Focusable itself unless {@code end} holds the focus. */
    private LinearLayout line(LinearLayout card, CharSequence title, View end, boolean focusable) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(60));
        row.setPadding(dp(18), dp(6), dp(10), dp(6));
        TextView name = text(title, 17, 0);
        name.setTextColor(ink(0xFF0B1220, Color.WHITE));
        name.setDuplicateParentStateEnabled(true);
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        if (end != null) row.addView(end);
        if (focusable) {
            row.setFocusable(true);
            row.setBackground(focusFill(dp(18)));
            if (firstFocus == null) firstFocus = row;
        }
        if (card.getChildCount() > 0) {
            View divider = new View(this);
            divider.setBackgroundColor(0x1FFFFFFF);
            LinearLayout.LayoutParams hair = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1) / 2));
            hair.setMargins(dp(18), 0, dp(18), 0);
            card.addView(divider, hair);
        }
        card.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return row;
    }

    /** Inline buttons, one picked; Left and Right move between them, OK picks. */
    private void segmentRow(LinearLayout card, CharSequence title, CharSequence[] labels, Supplier<Integer> current,
                            IntConsumer pick) {
        LinearLayout buttons = new LinearLayout(this);
        buttons.setPadding(dp(4), dp(4), dp(4), dp(4));
        buttons.setBackground(rounded(0x1FFFFFFF, 0, dp(20)));
        TextView[] options = new TextView[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final int which = i;
            TextView option = text(labels[i], 15, 0);
            option.setGravity(Gravity.CENTER);
            option.setMinWidth(dp(56));
            option.setPadding(dp(14), 0, dp(14), 0);
            option.setFocusable(true);
            option.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_focused},
                    {android.R.attr.state_selected}, {}}, new int[]{0xFF0B1220, Color.WHITE, 0xB3FFFFFF}));
            StateListDrawable look = new StateListDrawable();
            look.addState(new int[]{android.R.attr.state_focused}, rounded(Color.WHITE, 0, dp(16)));
            look.addState(new int[]{android.R.attr.state_selected}, rounded(0x4DFFFFFF, 0, dp(16)));
            look.addState(new int[0], rounded(Color.TRANSPARENT, 0, dp(16)));
            option.setBackground(look);
            option.setOnClickListener(v -> {
                if (current.get() == which) return;
                pick.accept(which);
                changed();
            });
            options[i] = option;
            buttons.addView(option, new LinearLayout.LayoutParams(-2, dp(40)));
        }
        line(card, title, buttons, false);
        if (firstFocus == null) firstFocus = options[Math.max(0, Math.min(labels.length - 1, current.get()))];
        refreshers.add(() -> {
            int picked = current.get();
            for (int i = 0; i < options.length; i++) options[i].setSelected(i == picked);
        });
    }

    /** On/off with a switch like a phone's: green track while on. OK flips it. */
    private static final int SWITCH_OFF = 0xFF687587;
    private static final int SWITCH_ON = 0xFF148447;

    private void switchRow(LinearLayout card, CharSequence title, Supplier<Boolean> on,
                           java.util.function.Consumer<Boolean> set) {
        FrameLayout track = new FrameLayout(this);
        GradientDrawable trackShape = rounded(SWITCH_OFF, 0, dp(15));
        track.setBackground(trackShape);
        View thumb = new View(this);
        GradientDrawable knob = new GradientDrawable();
        knob.setShape(GradientDrawable.OVAL);
        knob.setColor(Color.WHITE);
        thumb.setBackground(knob);
        thumb.setElevation(dp(1));
        track.addView(thumb, new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER_VERTICAL | Gravity.START));
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(52), dp(30));
        size.setMarginEnd(dp(8));
        track.setLayoutParams(size);
        track.setPadding(dp(2), 0, dp(2), 0);
        LinearLayout row = line(card, title, track, true);
        row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        row.getChildAt(0).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        track.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View view, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(view, info);
                info.setClassName(Switch.class.getName());
                info.setText(title);
                info.setCheckable(true);
                info.setChecked(on.get());
            }
        });
        row.setOnClickListener(v -> {
            set.accept(!on.get());
            changed();
        });
        refreshers.add(() -> {
            boolean value = on.get();
            if (Build.VERSION.SDK_INT >= 30) row.setStateDescription(getText(value ? R.string.on : R.string.off));
            trackShape.setColor(value ? SWITCH_ON : SWITCH_OFF);
            float to = value ? dp(22) : 0f;
            if (thumb.isLaidOut() && config.animations && !config.reducedMotion) {
                thumb.animate().translationX(to).setDuration(160).start();
            } else {
                thumb.setTranslationX(to);
            }
        });
    }

    /** The current value and a chevron; OK opens the picker. */
    private void pickerRow(LinearLayout card, CharSequence title, Supplier<String> value, Runnable pick) {
        LinearLayout end = new LinearLayout(this);
        end.setGravity(Gravity.CENTER_VERTICAL);
        end.setDuplicateParentStateEnabled(true);
        TextView shown = text("", 15, 0);
        shown.setTextColor(ink(0x990B1220, 0x99FFFFFF));
        shown.setDuplicateParentStateEnabled(true);
        end.addView(shown);
        TextView chevron = text("›", 22, 0);
        chevron.setTextColor(ink(0x990B1220, 0x80FFFFFF));
        chevron.setDuplicateParentStateEnabled(true);
        chevron.setPadding(dp(12), 0, dp(10), dp(2));
        end.addView(chevron);
        LinearLayout row = line(card, title, end, true);
        row.setOnClickListener(v -> pick.run());
        refreshers.add(() -> shown.setText(value.get()));
    }

    private void actionRow(LinearLayout card, CharSequence title, Runnable action) {
        LinearLayout row = line(card, title, null, true);
        row.setOnClickListener(v -> action.run());
    }

    // ---- choices -------------------------------------------------------------------------------------------

    /** Back to the theme's (or config.xml's) layout and look: what used to be "Follow theme". */
    private void reset() {
        if (!hasOnTvChoices()) {
            Toast.makeText(this, R.string.settings_reset_nothing, Toast.LENGTH_SHORT).show();
            return;
        }
        choices.edit().remove("columns").remove(Config.ROWS_BELOW_DOCK_KEY).remove("animations")
                .remove("advanced_effects").remove(Config.WALLPAPER_CHOICE_KEY)
                .remove(Config.DOCK_OPACITY_KEY).remove(Config.CLOCK_FORMAT_KEY).remove(OpenOnStart.KEY).commit();
        config = Config.load(this);
        changed();
        Toast.makeText(this, R.string.settings_reset_done, Toast.LENGTH_SHORT).show();
    }

    private boolean hasOnTvChoices() {
        return choices.contains("columns") || choices.contains(Config.ROWS_BELOW_DOCK_KEY)
                || choices.contains("animations") || choices.contains("advanced_effects")
                || choices.contains(Config.WALLPAPER_CHOICE_KEY) || choices.contains(Config.DOCK_OPACITY_KEY)
                || choices.contains(Config.CLOCK_FORMAT_KEY) || choices.contains(OpenOnStart.KEY);
    }

    private void showPreviewSources() {
        if (!TvHomeCards.allowed(this)) {
            requestPermissions(new String[]{TvHomeCards.PERMISSION}, TvContentHome.REQUEST_LISTINGS);
            return;
        }
        if (loadingPreviewSources) return;
        loadingPreviewSources = true;
        new Thread(() -> {
            java.util.Map<String, String> apps = new java.util.LinkedHashMap<>();
            for (TvHomeCards.Card card : TvHomeCards.read(this, false)) {
                String pkg = card.open.getPackage();
                apps.computeIfAbsent(pkg, key -> {
                    String label = TvHomeCards.appName(this, key);
                    return label.isEmpty() ? key : label;
                });
            }
            List<String> packages = new ArrayList<>(apps.keySet());
            packages.sort((a, b) -> apps.get(a).compareToIgnoreCase(apps.get(b)));
            runOnUiThread(() -> {
                loadingPreviewSources = false;
                if (isFinishing() || isDestroyed()) return;
                if (packages.isEmpty()) {
                    Toast.makeText(this, R.string.tv_preview_no_sources, Toast.LENGTH_SHORT).show();
                    return;
                }
                showSourcePicker(packages, apps);
            });
        }, "tv-preview-sources").start();
    }

    /**
     * Featured apps as a full-screen glass page: each app that publishes titles, its icon and a switch, saved as
     * soon as it is flipped. Use defaults goes back to the launcher's own choice; Done or Back closes.
     */
    private void showSourcePicker(List<String> packages, java.util.Map<String, String> names) {
        java.util.Set<String> saved = TvPreviewSettings.sources(this);
        java.util.Set<String> selected = new java.util.HashSet<>();
        for (String pkg : packages) if (TvPreviewSettings.includes(saved, pkg)) selected.add(pkg);
        android.app.Dialog dialog = new QuietDialog(this);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        FrameLayout root = Glass.backdrop(this, 0xA6050810);
        ScrollView scroller = new ScrollView(this);
        scroller.setVerticalScrollBarEnabled(false);
        scroller.setClipToPadding(false);
        scroller.setPadding(0, dp(44), 0, dp(56));
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        scroller.addView(column, new FrameLayout.LayoutParams(dp(640), -2, Gravity.CENTER_HORIZONTAL));
        root.addView(scroller, new FrameLayout.LayoutParams(-1, -1));

        TextView title = text(getText(R.string.tv_preview_sources), 30, Color.WHITE);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setPadding(dp(8), 0, 0, dp(4));
        column.addView(title);
        TextView hint = text(getText(R.string.tv_preview_sources_hint), 14, 0x99FFFFFF);
        hint.setPadding(dp(8), 0, 0, dp(18));
        column.addView(hint);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(6), dp(6), dp(6), dp(6));
        card.setBackground(rounded(0x24FFFFFF, 0x2EFFFFFF, dp(24)));
        column.addView(card);
        View first = null;
        for (String pkg : packages) {
            FrameLayout track = new FrameLayout(this);
            GradientDrawable trackShape = rounded(SWITCH_OFF, 0, dp(15));
            track.setBackground(trackShape);
            track.setPadding(dp(2), 0, dp(2), 0);
            View thumb = new View(this);
            GradientDrawable knob = new GradientDrawable();
            knob.setShape(GradientDrawable.OVAL);
            knob.setColor(Color.WHITE);
            thumb.setBackground(knob);
            track.addView(thumb, new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER_VERTICAL | Gravity.START));
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(52), dp(30));
            size.setMarginEnd(dp(8));
            track.setLayoutParams(size);
            LinearLayout row = line(card, names.get(pkg), track, true);
            ImageView icon = new ImageView(this);
            try {
                icon.setImageDrawable(getPackageManager().getApplicationIcon(pkg));
            } catch (PackageManager.NameNotFoundException ignored) {
                // Gone since the list was read; the row still names it.
            }
            LinearLayout.LayoutParams iconSize = new LinearLayout.LayoutParams(dp(32), dp(32));
            iconSize.setMarginEnd(dp(14));
            row.addView(icon, 0, iconSize);
            Runnable show = () -> {
                boolean on = selected.contains(pkg);
                trackShape.setColor(on ? SWITCH_ON : SWITCH_OFF);
                thumb.setTranslationX(on ? dp(22) : 0f);
            };
            show.run();
            row.setOnClickListener(v -> {
                if (!selected.remove(pkg)) selected.add(pkg);
                show.run();
                savePreviewSources(new java.util.HashSet<>(selected));
            });
            if (first == null) first = row;
        }
        if (firstFocus == card.getChildAt(0)) firstFocus = null;

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.END);
        actions.setPadding(0, dp(18), 0, 0);
        TextView defaults = Glass.pill(this, getText(R.string.tv_preview_use_defaults));
        defaults.setOnClickListener(v -> {
            savePreviewSources(null);
            dialog.dismiss();
        });
        TextView done = Glass.pill(this, getText(R.string.settings_done));
        done.setOnClickListener(v -> dialog.dismiss());
        LinearLayout.LayoutParams pillSize = new LinearLayout.LayoutParams(-2, dp(44));
        pillSize.setMarginStart(dp(12));
        actions.addView(defaults, new LinearLayout.LayoutParams(-2, dp(44)));
        actions.addView(done, pillSize);
        column.addView(actions);

        dialog.setContentView(root);
        android.view.Window window = dialog.getWindow();
        window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        window.setWindowAnimations(0);
        dialog.show();
        window.setLayout(-1, -1);
        if (first != null) first.requestFocus();
        if (config.animations && !config.reducedMotion) {
            root.setAlpha(0f);
            root.animate().alpha(1f).setDuration(200).start();
        }
    }

    private void savePreviewSources(java.util.Set<String> sources) {
        TvPreviewSettings.setSources(this, sources);
        changed();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == TvContentHome.REQUEST_LISTINGS && TvHomeCards.allowed(this)) showPreviewSources();
    }

    /** The theme's wallpapers (and its single wallpaper.jpg); empty when the theme has none to choose from. */
    private List<File> wallpapers() {
        File dir = Config.dir(this);
        List<File> images = new ArrayList<>(WallpaperRotation.images(dir == null ? null : new File(dir, "wallpapers")));
        File single = dir == null ? null : new File(dir, Config.WALLPAPER_NAME);
        if (single != null && single.isFile()) images.add(0, single);
        return images;
    }

    private String wallpaperLabel() {
        String current = choices.getString(Config.WALLPAPER_CHOICE_KEY, null);
        return "none".equals(current) ? getString(R.string.wallpaper_none)
                : current != null ? current : getString(R.string.wallpaper_theme_default);
    }

    private void showWallpaperPicker() {
        List<File> images = wallpapers();
        CharSequence[] labels = new CharSequence[images.size() + 2];
        labels[0] = getString(R.string.wallpaper_theme_default);
        for (int i = 0; i < images.size(); i++) labels[i + 1] = images.get(i).getName();
        labels[images.size() + 1] = getString(R.string.wallpaper_none);
        String current = choices.getString(Config.WALLPAPER_CHOICE_KEY, null);
        int checked = current == null ? 0 : "none".equals(current) ? images.size() + 1 : indexOf(images, current) + 1;
        Glass.choose(this, getText(R.string.wallpaper_label), labels, checked, which -> {
            if (which == 0) choices.edit().remove(Config.WALLPAPER_CHOICE_KEY).apply();
            else choices.edit().putString(Config.WALLPAPER_CHOICE_KEY,
                    which == images.size() + 1 ? "none" : images.get(which - 1).getName()).apply();
            changed();
        });
    }

    /** Off, then every app with a TV entry point by name. Saved at once; it is read on the next boot. */
    private void showOpenOnStartPicker() {
        PackageManager pm = getPackageManager();
        List<String[]> apps = new ArrayList<>();
        Intent tv = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        for (ResolveInfo r : pm.queryIntentActivities(tv, 0)) {
            String pkg = r.activityInfo.packageName;
            if (pkg.equals(getPackageName())) continue;
            boolean seen = false;
            for (String[] a : apps) seen |= a[1].equals(pkg);
            if (!seen) apps.add(new String[]{r.loadLabel(pm).toString(), pkg});
        }
        Collections.sort(apps, (a, b) -> a[0].compareToIgnoreCase(b[0]));
        String[] labels = new String[apps.size() + 1];
        labels[0] = getString(R.string.off);
        String current = choices.getString(OpenOnStart.KEY, "");
        int checked = 0;
        for (int i = 0; i < apps.size(); i++) {
            labels[i + 1] = apps.get(i)[0];
            if (apps.get(i)[1].equals(current)) checked = i + 1;
        }
        Glass.choose(this, getText(R.string.open_on_start_label), labels, checked, which -> {
            if (which == 0) choices.edit().remove(OpenOnStart.KEY).apply();
            else {
                OpenOnStart.skipThisBoot(this);
                choices.edit().putString(OpenOnStart.KEY, apps.get(which - 1)[1]).apply();
            }
            refresh();
        });
    }

    /** The picked app's name, its package when it is gone, or Off. */
    private String openOnStartLabel() {
        String pkg = choices.getString(OpenOnStart.KEY, "");
        if (pkg.isEmpty()) return getString(R.string.off);
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    /**
     * A choice was saved. Home rebuilds when it next resumes because the change count moved, whether these
     * settings are left with Back or with the remote's Home button (which cancels the activity result).
     */
    private void changed() {
        setResult(RESULT_OK);
        choices.edit().putLong(Config.SETTINGS_REVISION_KEY,
                choices.getLong(Config.SETTINGS_REVISION_KEY, 0) + 1).apply();
        refresh();
    }

    private void refresh() {
        for (Runnable refresher : refreshers) refresher.run();
    }

    private void open(Intent intent) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, R.string.not_available, Toast.LENGTH_LONG).show();
        }
    }

    // ---- look ----------------------------------------------------------------------------------------------

    private TextView text(CharSequence value, float size, int color) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        if (color != 0) text.setTextColor(color);
        text.setSingleLine(true);
        text.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return text;
    }

    private static ColorStateList ink(int focused, int rest) {
        return new ColorStateList(new int[][]{{android.R.attr.state_focused}, {}}, new int[]{focused, rest});
    }

    /** White when focused, clear otherwise: the row lights up inside its card. */
    private StateListDrawable focusFill(int radius) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, rounded(Color.WHITE, 0, radius));
        states.addState(new int[0], rounded(Color.TRANSPARENT, 0, radius));
        return states;
    }

    private GradientDrawable rounded(int fill, int stroke, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(radius);
        if (stroke != 0) shape.setStroke(Math.max(1, dp(1)), stroke);
        return shape;
    }

    private static int indexOf(int[] values, int value) {
        for (int i = 0; i < values.length; i++) if (values[i] == value) return i;
        return 0;
    }

    private static int indexOf(List<File> images, String name) {
        if (name == null) return -1;
        for (int i = 0; i < images.size(); i++) if (images.get(i).getName().equals(name)) return i;
        return -1;
    }

    private int dp(float value) {
        return Math.round(value * density);
    }
}
