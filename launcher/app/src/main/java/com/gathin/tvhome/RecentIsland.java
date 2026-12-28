package com.gathin.tvhome;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.transition.ChangeBounds;
import android.transition.Fade;
import android.transition.TransitionManager;
import android.transition.TransitionSet;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The island in the top bar's centre, a dark capsule like a phone's: the apps last opened from Home as small
 * circles. Focused, it grows into a row of large circles with their names and a Clear circle (More when there
 * are more apps than fit), frosting what is behind; Left and Right pick one, OK opens it, and focus leaving
 * folds it back. Gone while nothing was opened.
 */
final class RecentIsland {
    interface Host {
        List<AppAdapter.Entry> recents();
        void open(AppAdapter.Entry entry);
        /** Ends the recent apps left in the background and empties the list. */
        void clearRecents();
        /** Opens the Recently opened panel with every recent app. */
        void openRecents();
        /** Frosts and dims Home behind the open island, or clears it again. */
        void frostBehind(boolean frosted);
        /** Down from the island: the banner when it shows, else the dock. */
        void focusBelow();
        /** Right past the island's last circle: the top bar's buttons. */
        void focusTopButtons();
    }

    /** App circles shown; with more apps than this the last circle is More instead of Clear. */
    private static final int MAX = 3;
    /** The circles not in focus, and their names, sit back like the reference's. */
    private static final float RESTING = 0.55f;
    private final Activity activity;
    private final Host host;
    private final LinearLayout island;
    /** A full-width strip over the screen that holds the island, so it grows without moving the top bar. */
    private final FrameLayout layer;
    private final View anchor;
    private boolean hidden;
    /** Launcher settings can turn the island off; it then never shows. */
    private final boolean enabled;
    private static final String ENABLED = "recent_island";
    private final float density;
    private final boolean animate;
    private boolean open;
    private List<AppAdapter.Entry> displayed = java.util.Collections.emptyList();
    private boolean displayedMore;

    RecentIsland(Activity activity, FrameLayout root, View anchor, Host host, boolean animate) {
        this.activity = activity;
        this.host = host;
        this.animate = animate;
        this.anchor = anchor;
        enabled = enabled(activity);
        density = activity.getResources().getDisplayMetrics().density;
        island = new LinearLayout(activity);
        island.setGravity(Gravity.CENTER);
        island.setClipChildren(false);   // the focused circle's glow spills past its cell
        island.setClipToPadding(false);
        island.setFocusable(true);
        island.setContentDescription(activity.getString(R.string.recent_opened));
        island.setVisibility(View.GONE);
        StateListDrawable capsule = new StateListDrawable();
        capsule.addState(new int[]{android.R.attr.state_focused}, capsule(Color.WHITE, 2));
        capsule.addState(new int[0], capsule(0x33FFFFFF, 1));
        island.setBackground(capsule);
        island.setOnFocusChangeListener((v, focused) -> {
            if (focused) expand();
        });
        layer = new FrameLayout(activity);
        layer.setClipChildren(false);
        layer.forceHasOverlappingRendering(false);   // faded without a buffer that would clip the glow
        layer.addView(island, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));
        root.addView(layer, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));
        // Level with the top bar's round buttons, wherever the bar lays them out.
        anchor.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> place());
        island.getViewTreeObserver().addOnGlobalFocusChangeListener((before, now) -> {
            if (open && !inside(now)) collapse();
        });
    }

    /** Reads the recent apps again; call when Home comes back to the front or the list changed. */
    static boolean enabled(android.content.Context context) {
        return !TvExperience.active(context, TvExperience.CINEMA) && context.getSharedPreferences(Config.SETTINGS_NAME, 0).getBoolean(ENABLED, true);
    }

    static void setEnabled(android.content.Context context, boolean on) {
        context.getSharedPreferences(Config.SETTINGS_NAME, 0).edit().putBoolean(ENABLED, on).apply();
    }

    /** Fades with the top bar while the banner fills the screen. */
    void setFaded(boolean faded, boolean animate) {
        layer.animate().cancel();
        if (animate) layer.animate().alpha(faded ? 0.5f : 1f).setDuration(faded ? 200 : 160).start();
        else layer.setAlpha(faded ? 0.5f : 1f);
    }

    void refresh() {
        List<AppAdapter.Entry> all = enabled ? host.recents() : java.util.Collections.emptyList();
        List<AppAdapter.Entry> entries = new ArrayList<>(all.subList(0, Math.min(MAX, all.size())));
        boolean more = all.size() > MAX;
        if (displayed.equals(entries) && displayedMore == more) return;
        if (entries.isEmpty()) {
            displayed = entries;
            displayedMore = false;
            if (island.hasFocus()) host.focusBelow();
            open = false;
            island.removeAllViews();
            island.setVisibility(View.GONE);
            return;
        }
        if (open) return;   // never rebuilt under the remote; the next fold-up shows the new list
        island.removeAllViews();
        for (AppAdapter.Entry entry : entries) {
            island.addView(cell(icon(entry), entry.label, v -> {
                host.focusBelow();
                host.open(entry);
            }, false));
        }
        // Beyond what fits, More opens the full list (Clear all is in there); otherwise Clear right here.
        displayed = entries;
        displayedMore = more;
        island.addView(cell(null, activity.getString(more ? R.string.island_more : R.string.recent_clear),
                v -> {
                    if (more) host.openRecents();
                    else host.clearRecents();
                }, more));
        island.setFocusable(true);
        island.setVisibility(View.VISIBLE);
        apply(false);
    }

    /** Hides the island with the top bar (the expanded app grid) and brings it back. */
    void setHidden(boolean hidden) {
        this.hidden = hidden;
        layer.setVisibility(hidden ? View.GONE : View.VISIBLE);
    }

    private void place() {
        Rect at = new Rect(0, 0, anchor.getWidth(), anchor.getHeight());
        ((ViewGroup) layer.getParent()).offsetDescendantRectToMyCoords(anchor, at);
        layer.setTranslationY(at.top + (anchor.getHeight() - dp(38)) / 2f);
    }

    boolean isOpen() {
        return open;
    }

    /** Moves focus to the island, which opens it. False when there is no island to go to. */
    boolean focus() {
        return !hidden && island.getVisibility() == View.VISIBLE && island.requestFocus();
    }

    private void expand() {
        if (open || island.getChildCount() == 0) return;
        open = true;
        host.frostBehind(true);
        transition();
        apply(true);
        // The first circle takes focus before the island stops being focusable, so focus never leaves it.
        island.getChildAt(0).requestFocus();
        island.setFocusable(false);
    }

    private void collapse() {
        if (!open) return;
        open = false;
        host.frostBehind(false);
        transition();
        apply(false);
        island.setFocusable(true);
    }

    private void transition() {
        if (!animate) return;
        TransitionSet morph = new TransitionSet()
                .addTransition(new ChangeBounds())
                .addTransition(new Fade())
                .setOrdering(TransitionSet.ORDERING_TOGETHER)
                .setDuration(240)
                .setInterpolator(new DecelerateInterpolator(1.8f));
        TransitionManager.beginDelayedTransition(layer, morph);
    }

    /** Folded: small circles, no names, no More. Open: large circles with names, More last, all focusable. */
    private void apply(boolean expanded) {
        int padding = dp(expanded ? 14 : 6);
        island.setPadding(padding, dp(expanded ? 8 : 6), padding, dp(expanded ? 8 : 6));
        int last = island.getChildCount() - 1;
        for (int i = 0; i <= last; i++) {
            LinearLayout cell = (LinearLayout) island.getChildAt(i);
            boolean more = i == last;
            cell.setVisibility(more && !expanded ? View.GONE : View.VISIBLE);
            cell.setFocusable(expanded);
            cell.setAlpha(expanded ? RESTING : 1f);
            LinearLayout.LayoutParams place = (LinearLayout.LayoutParams) cell.getLayoutParams();
            place.width = expanded ? dp(72) : ViewGroup.LayoutParams.WRAP_CONTENT;
            place.setMarginStart(i == 0 ? 0 : dp(expanded ? 4 : 5));
            cell.setLayoutParams(place);
            View disc = cell.getChildAt(0);
            ViewGroup.LayoutParams size = disc.getLayoutParams();
            size.width = size.height = dp(expanded ? 48 : 26);
            disc.setLayoutParams(size);
            inset(disc, expanded ? 4 : 2);
            cell.getChildAt(1).setVisibility(expanded ? View.VISIBLE : View.GONE);
        }
    }

    /** One circle, its name under it once open; {@code icon} null draws Clear (a cross) or More (a plus). */
    private LinearLayout cell(Drawable icon, CharSequence label, View.OnClickListener click, boolean more) {
        LinearLayout cell = new LinearLayout(activity);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setClipChildren(false);
        cell.setContentDescription(label);
        cell.setOnClickListener(click);
        cell.setOnKeyListener(this::onKey);
        cell.setOnFocusChangeListener((v, focused) -> {
            v.setAlpha(focused ? 1f : RESTING);
            ViewGroup parts = (ViewGroup) v;
            inset(parts.getChildAt(0), focused ? 10 : 4);   // the icon steps inside the ring
            ((TextView) parts.getChildAt(1)).setTypeface(Typeface.create("sans-serif-medium",
                    focused ? Typeface.BOLD : Typeface.NORMAL));
        });

        // The disc: a white circle behind the icon (dark with a cross for Clear). Focused, as in the reference: a
        // white ring with a dark gap inside it and a soft blue glow outside, the glow a radial gradient, not a blur.
        FrameLayout disc = new FrameLayout(activity);
        disc.setDuplicateParentStateEnabled(true);
        int faceColor = icon == null ? 0xFF2B2F36 : Color.WHITE;
        GradientDrawable glow = new GradientDrawable();
        glow.setShape(GradientDrawable.OVAL);
        glow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        glow.setColors(new int[]{0xB03D8BFF, 0x553D8BFF, 0x003D8BFF});
        glow.setGradientRadius(dp(40));
        LayerDrawable lit = new LayerDrawable(new Drawable[]{glow, oval(Color.WHITE), oval(0xFF030405), oval(faceColor)});
        lit.setLayerInset(0, -dp(14), -dp(14), -dp(14), -dp(14));
        lit.setLayerInset(2, dp(3), dp(3), dp(3), dp(3));
        lit.setLayerInset(3, dp(6), dp(6), dp(6), dp(6));
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, lit);
        states.addState(new int[0], oval(faceColor));
        disc.setBackground(states);
        if (icon != null) {
            ImageView image = new ImageView(activity);
            image.setImageDrawable(icon);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            image.setBackground(oval(Color.WHITE));
            image.setClipToOutline(true);
            disc.addView(image, new FrameLayout.LayoutParams(-1, -1));
        } else {
            TextView cross = new TextView(activity);
            cross.setText(more ? "+" : "\u2715");
            cross.setTextColor(Color.WHITE);
            cross.setTextSize(16);
            cross.setGravity(Gravity.CENTER);
            disc.addView(cross, new FrameLayout.LayoutParams(-1, -1));
        }
        cell.addView(disc, new LinearLayout.LayoutParams(dp(26), dp(26)));

        TextView name = new TextView(activity);
        name.setText(label);
        name.setTextSize(11);
        name.setTextColor(0xF2FFFFFF);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setGravity(Gravity.CENTER);
        name.setPadding(dp(2), dp(4), dp(2), 0);
        name.setVisibility(View.GONE);
        cell.addView(name, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        cell.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return cell;
    }

    /** Keeps focus in the open island above it and at its left end; Right past the end reaches the top bar. */
    private boolean onKey(View v, int code, KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
        int index = island.indexOfChild(v);
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_DOWN:
                host.focusBelow();
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return index == 0;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (index < island.getChildCount() - 1) return false;
                host.focusTopButtons();
                return true;
            default:
                return false;
        }
    }

    private void inset(View disc, int dp) {
        disc.setPadding(dp(dp), dp(dp), dp(dp), dp(dp));
    }

    private boolean inside(View view) {
        for (View at = view; at != null; at = at.getParent() instanceof View ? (View) at.getParent() : null) {
            if (at == island) return true;
        }
        return false;
    }

    /** The tile's icon, copied: one Drawable drawn by two views would fight over its bounds. */
    private Drawable icon(AppAdapter.Entry entry) {
        Drawable source = entry.icon;
        if (source == null) {
            try {
                source = activity.getPackageManager().getApplicationIcon(entry.pkg);
            } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {
                return null;
            }
        }
        Drawable.ConstantState state = source.getConstantState();
        return state == null ? source : state.newDrawable(activity.getResources()).mutate();
    }

    private GradientDrawable oval(int fill) {
        GradientDrawable oval = new GradientDrawable();
        oval.setShape(GradientDrawable.OVAL);
        oval.setColor(fill);
        return oval;
    }

    /** Near-black like a phone's island, ringed: faintly at rest, white while focused but still folded. */
    private GradientDrawable capsule(int stroke, int strokeDp) {
        GradientDrawable capsule = new GradientDrawable();
        capsule.setColor(0xF2030405);
        capsule.setCornerRadius(dp(60));
        capsule.setStroke(dp(strokeDp), stroke);
        return capsule;
    }

    private int dp(float value) {
        return Math.round(value * density);
    }
}
