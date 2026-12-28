package com.gathin.tvhome;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.function.Consumer;

/** A D-pad friendly artwork strip for recently opened apps and a compact grid for a folder. */
final class AppCollectionPanel {
    interface RecentActions {
        void remove(AppAdapter.Entry entry);
        void appInfo(AppAdapter.Entry entry);
        void clear();
    }
    private static final int DIM_TEXT = 0x99E6EEF8;
    private static final float RESTING_ALPHA = 0.55f;
    private static final float FOCUS_SCALE = 1.06f;
    private final MainActivity activity;
    private final float density;

    AppCollectionPanel(MainActivity activity) {
        this.activity = activity;
        density = activity.getResources().getDisplayMetrics().density;
    }

    Dialog show(CharSequence title, List<AppAdapter.Entry> entries, boolean animate,
                Consumer<AppAdapter.Entry> open, Consumer<AppAdapter.Entry> menu, RecentActions recents,
                FolderTransitionDialog folder) {
        if (recents != null) return showRecents(title, entries, animate, open, recents);
        Dialog dialog = folder == null ? new Dialog(activity) : folder;
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20), dp(16), dp(20), dp(18));
        panel.setBackgroundResource(folder == null ? R.drawable.glass_panel : R.drawable.folder_glass);

        TextView heading = text(title, 24);
        heading.setPadding(dp(5), 0, dp(5), dp(12));
        panel.addView(heading);
        int screenWidth = activity.getResources().getDisplayMetrics().widthPixels;
        int width = Math.min(dp(602), screenWidth - dp(80));
        int cellWidth = (width - dp(44)) / 3;
        int artworkHeight = cellWidth * 9 / 16;
        LinearLayout rows = new LinearLayout(activity);
        rows.setOrientation(LinearLayout.VERTICAL);
        if (entries.isEmpty()) rows.addView(text(activity.getString(R.string.recent_empty), 16));
        ScrollView scroller = new ScrollView(activity);
        scroller.setVerticalScrollBarEnabled(false);
        scroller.addView(rows);
        int maxHeight = activity.getResources().getDisplayMetrics().heightPixels - dp(150);
        int wanted = ((entries.size() + 2) / 3) * (artworkHeight + dp(44));
        panel.addView(scroller, new LinearLayout.LayoutParams(-1, Math.min(maxHeight, wanted)));

        LinearLayout row = rows;
        View first = null;
        for (int i = 0; i < entries.size(); i++) {
            if (i % 3 == 0) {
                row = new LinearLayout(activity);
                row.setGravity(Gravity.CENTER_HORIZONTAL);
                rows.addView(row);
            }
            AppAdapter.Entry entry = entries.get(i);
            View tile = tile(entry, cellWidth, artworkHeight);
            if (first == null) first = tile;
            tile.setId(View.generateViewId());
            tile.setOnClickListener(v -> {
                if (folder != null) folder.leave(() -> open.accept(entry));
                else {
                    dialog.dismiss();
                    open.accept(entry);
                }
            });
            tile.setOnLongClickListener(v -> {
                menu.accept(entry);
                return true;
            });
            row.addView(tile);
        }

        if (folder != null) folder.present(panel, width);
        else present(dialog, panel, width);
        if (first != null) first.requestFocus();
        if (animate && folder == null) {
            panel.setAlpha(0f);
            panel.setTranslationY(dp(10));
            panel.animate().alpha(1f).translationY(0f).setDuration(180).start();
        }
        return dialog;
    }

    /**
     * Recently opened, full screen over Home's frost: a header with Clear all and a strip of large artwork cards
     * (the focused one lifts, the rest dim, each says when Home last opened it). OK on a card opens the app; a
     * round close button shows under the selected card, Down then OK takes the app off the list and ends it in
     * the background, right here.
     */
    Dialog showRecents(CharSequence title, List<AppAdapter.Entry> entries, boolean animate,
                       Consumer<AppAdapter.Entry> open, RecentActions recents) {
        Dialog dialog = new QuietDialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        FrameLayout root = Glass.backdrop(activity, 0x99050810);
        LinearLayout page = new LinearLayout(activity);
        page.setOrientation(LinearLayout.VERTICAL);
        // The header keeps the side margins; the strip runs to the screen's edges so cards scroll off them
        // cleanly instead of being cut (or faded) at an inner edge.
        page.setPadding(0, dp(48), 0, dp(40));
        page.setClipChildren(false);
        root.addView(page, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(64), 0, dp(64), 0);
        TextView heading = text(title, 30);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        page.addView(header);

        if (entries.isEmpty()) {
            TextView empty = text(activity.getString(R.string.recent_empty), 18);
            empty.setPadding(dp(64), 0, dp(64), 0);
            empty.setTextColor(DIM_TEXT);
            empty.setGravity(Gravity.CENTER);
            page.addView(empty, new LinearLayout.LayoutParams(-1, 0, 1));
            presentFull(dialog, root, animate);
            return dialog;
        }

        TextView clear = Glass.pill(activity, activity.getText(R.string.recent_clear));
        clear.setId(View.generateViewId());
        clear.setSoundEffectsEnabled(HomeCollections.navigationSounds(activity));
        clear.setOnClickListener(v -> {
            dialog.dismiss();
            recents.clear();
        });
        header.addView(clear, new LinearLayout.LayoutParams(-2, dp(44)));

        // A centred carousel: the picked card sits in the middle of the screen and the rest line up either side,
        // sliding along as Left and Right move the pick. Cards are placed on a full-width layer by translation, so
        // a focused card's lift has room on every side.
        int screenWidth = activity.getResources().getDisplayMetrics().widthPixels;
        int cellWidth = Math.round((screenWidth - dp(128)) / 4.25f);
        int artworkHeight = cellWidth * 9 / 16;
        int step = cellWidth + dp(28);
        FrameLayout strip = new FrameLayout(activity);
        strip.setClipChildren(false);
        strip.setClipToPadding(false);   // the focused card's lift rises into the padding; cut there, its top was clipped
        strip.setPadding(0, dp(24), 0, dp(16));
        page.addView(new View(activity), new LinearLayout.LayoutParams(-1, 0, 1));
        page.addView(strip, new LinearLayout.LayoutParams(-1, -2));
        page.addView(new View(activity), new LinearLayout.LayoutParams(-1, 0, 1));

        List<View> columns = new java.util.ArrayList<>();
        List<View> cards = new java.util.ArrayList<>();
        List<View> closers = new java.util.ArrayList<>();
        int[] picked = {0};
        Runnable place = () -> {
            int centre = (screenWidth - cellWidth) / 2;
            for (int i = 0; i < columns.size(); i++) {
                float x = centre + (i - picked[0]) * step;
                View column = columns.get(i);
                if (animate && column.isLaidOut()) {
                    column.animate().translationX(x).setDuration(260)
                            .setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f)).start();
                } else {
                    column.setTranslationX(x);
                }
            }
        };
        java.util.function.IntConsumer pick = index -> {
            picked[0] = index;
            for (int i = 0; i < cards.size(); i++) {
                cards.get(i).setSelected(i == index);
                cards.get(i).setAlpha(i == index ? 1f : RESTING_ALPHA);
            }
            showOnly(closers, closers.get(index), animate);
            clear.setNextFocusDownId(cards.get(index).getId());
            place.run();
        };
        for (AppAdapter.Entry entry : entries) {
            LinearLayout column = new LinearLayout(activity);
            column.setOrientation(LinearLayout.VERTICAL);
            column.setGravity(Gravity.CENTER_HORIZONTAL);
            column.setClipChildren(false);
            View card = recentCard(entry, cellWidth, artworkHeight);
            card.setId(View.generateViewId());
            ((LinearLayout.LayoutParams) card.getLayoutParams()).setMarginEnd(0);
            column.addView(card);
            TextView close = closeButton();
            close.setId(View.generateViewId());
            close.setContentDescription(activity.getString(R.string.recent_remove) + " " + entry.label);
            LinearLayout.LayoutParams under = new LinearLayout.LayoutParams(dp(52), dp(52));
            under.topMargin = dp(14);
            column.addView(close, under);
            strip.addView(column, new FrameLayout.LayoutParams(cellWidth, -2, Gravity.TOP | Gravity.LEFT));
            columns.add(column);
            cards.add(card);
            closers.add(close);

            card.setNextFocusUpId(clear.getId());
            close.setNextFocusUpId(card.getId());
            // Moves by order, not by where things are drawn: the carousel places cards by translation.
            View.OnKeyListener walk = (v, code, event) -> {
                if (event.getAction() != android.view.KeyEvent.ACTION_DOWN) return false;
                int index = cards.indexOf(card);
                boolean onClose = v == close;
                switch (code) {
                    case android.view.KeyEvent.KEYCODE_DPAD_LEFT:
                    case android.view.KeyEvent.KEYCODE_DPAD_RIGHT:
                        int to = index + (code == android.view.KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
                        if (to >= 0 && to < cards.size()) (onClose ? closers : cards).get(to).requestFocus();
                        return true;
                    case android.view.KeyEvent.KEYCODE_DPAD_DOWN:
                        if (!onClose) close.requestFocus();
                        return true;
                    case android.view.KeyEvent.KEYCODE_DPAD_UP:
                        (onClose ? card : clear).requestFocus();
                        return true;
                    default:
                        return false;
                }
            };
            card.setOnKeyListener(walk);
            close.setOnKeyListener(walk);
            card.setOnClickListener(v -> {
                dialog.dismiss();
                open.accept(entry);
            });
            card.setOnLongClickListener(v -> {
                recents.appInfo(entry);
                return true;
            });
            card.setOnFocusChangeListener((view, hasFocus) -> {
                settle(view, hasFocus ? FOCUS_SCALE : 1f, animate);
                if (hasFocus) pick.accept(cards.indexOf(card));
            });
            close.setOnFocusChangeListener((view, hasFocus) -> {
                if (hasFocus) pick.accept(cards.indexOf(card));
            });
            close.setOnClickListener(v -> {
                int index = cards.indexOf(card);
                recents.remove(entry);
                columns.remove(column);
                cards.remove(card);
                closers.remove(close);
                if (cards.isEmpty()) {
                    dialog.dismiss();
                    return;
                }
                int next = Math.min(index, cards.size() - 1);
                Runnable drop = () -> {
                    strip.removeView(column);
                    cards.get(next).requestFocus();
                    pick.accept(next);
                };
                if (animate) column.animate().alpha(0f).scaleX(0.9f).scaleY(0.9f).setDuration(160).withEndAction(drop).start();
                else drop.run();
            });
        }
        place.run();
        for (int i = 1; i < cards.size(); i++) cards.get(i).setAlpha(RESTING_ALPHA);

        presentFull(dialog, root, animate);
        cards.get(0).requestFocus();
        return dialog;
    }

    /** The round close button under a card: glass, white with a dark cross when focused, hidden until its card is picked. */
    private TextView closeButton() {
        TextView close = new TextView(activity);
        close.setText("\u2715");
        close.setTextSize(18);
        close.setGravity(Gravity.CENTER);
        close.setTextColor(Glass.ink());
        close.setFocusable(true);
        close.setSoundEffectsEnabled(HomeCollections.navigationSounds(activity));
        close.setBackground(Glass.focusWhite(activity, 26, 0x33FFFFFF, 0x40FFFFFF));
        close.setAlpha(0f);
        return close;
    }

    private void showOnly(List<View> closers, View shown, boolean animate) {
        for (View close : closers) {
            float to = close == shown ? 1f : 0f;
            if (animate) close.animate().alpha(to).setDuration(140).start();
            else close.setAlpha(to);
        }
    }

    /** Full screen, no window dim (the frost is the backdrop), fading in. */
    private void presentFull(Dialog dialog, View root, boolean animate) {
        dialog.setContentView(root);
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setWindowAnimations(0);
        dialog.show();
        window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
        if (animate) {
            root.setAlpha(0f);
            root.animate().alpha(1f).setDuration(220).start();
        }
    }

    private void present(Dialog dialog, View panel, int width) {
        dialog.setContentView(panel);
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setDimAmount(0.52f);
        window.setWindowAnimations(0);
        dialog.show();
        window.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
    }

    private void settle(View view, float scale, boolean animate) {
        view.animate().cancel();
        if (animate) view.animate().scaleX(scale).scaleY(scale).setDuration(150).start();
        else {
            view.setScaleX(scale);
            view.setScaleY(scale);
        }
    }

    /** Artwork with a white ring when focused (a faint one when selected), the name and when Home last opened it. */
    private View recentCard(AppAdapter.Entry entry, int width, int imageHeight) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(width, -2);
        size.setMarginEnd(dp(16));
        card.setLayoutParams(size);
        card.setFocusable(true);
        card.setContentDescription(entry.label);
        card.setSoundEffectsEnabled(HomeCollections.navigationSounds(activity));

        float radius = dp(14);
        FrameLayout imageFrame = new FrameLayout(activity);
        GradientDrawable imageShape = new GradientDrawable();
        imageShape.setColor(0xFF1A2434);
        imageShape.setCornerRadius(radius);
        imageFrame.setBackground(imageShape);
        imageFrame.setClipToOutline(true);
        imageFrame.setDuplicateParentStateEnabled(true);
        StateListDrawable ring = new StateListDrawable();
        ring.addState(new int[]{android.R.attr.state_focused}, ringShape(dp(3), 0xFFFFFFFF, radius));
        ring.addState(new int[]{android.R.attr.state_selected}, ringShape(dp(2), 0x66FFFFFF, radius));
        ring.addState(new int[0], ringShape(dp(1), 0x1FFFFFFF, radius));
        imageFrame.setForeground(ring);
        card.addView(imageFrame, new LinearLayout.LayoutParams(-1, imageHeight));
        ImageView art = new ImageView(activity);
        imageFrame.addView(art, new FrameLayout.LayoutParams(-1, -1));
        bindArtwork(art, entry);
        if (entry.banner == null && entry.icon == null) activity.whenTileArtworkReady(() -> bindArtwork(art, entry));

        TextView label = text(entry.label, 15);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        label.setPadding(dp(4), dp(12), dp(4), 0);
        card.addView(label);
        long opened = LastOpened.get(activity, entry.pkg);
        if (opened > 0) {
            TextView when = text(LastOpened.describe(activity, opened), 12);
            when.setTextColor(DIM_TEXT);
            when.setSingleLine(true);
            when.setEllipsize(android.text.TextUtils.TruncateAt.END);
            when.setPadding(dp(4), dp(2), dp(4), 0);
            card.addView(when);
        }
        return card;
    }

    private GradientDrawable ringShape(int stroke, int color, float radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(Color.TRANSPARENT);
        shape.setCornerRadius(radius);
        shape.setStroke(stroke, color);
        return shape;
    }

    private View tile(AppAdapter.Entry entry, int width, int imageHeight) {
        LinearLayout tile = new LinearLayout(activity);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setLayoutParams(new LinearLayout.LayoutParams(width, imageHeight + dp(44)));
        tile.setPadding(dp(6), dp(6), dp(6), 0);
        tile.setFocusable(true);
        tile.setContentDescription(entry.label);
        tile.setSoundEffectsEnabled(HomeCollections.navigationSounds(activity));
        StateListDrawable frame = new StateListDrawable();
        frame.addState(new int[]{android.R.attr.state_focused}, frame(0xFF275277, 0xFFA9E8FF));
        frame.addState(new int[]{android.R.attr.state_selected}, frame(0xFF234762, 0x6086C1DB));
        frame.addState(new int[0], frame(Color.TRANSPARENT, Color.TRANSPARENT));
        tile.setBackground(frame);

        FrameLayout imageFrame = new FrameLayout(activity);
        GradientDrawable imageShape = frame(0xFF162639, 0x404F7494);
        imageShape.setCornerRadius(AppAdapter.cornerRadius(width - dp(12), density));
        imageFrame.setBackground(imageShape);
        imageFrame.setClipToOutline(true);
        tile.addView(imageFrame, new LinearLayout.LayoutParams(-1, imageHeight));
        ImageView art = new ImageView(activity);
        imageFrame.addView(art, new FrameLayout.LayoutParams(-1, -1));
        bindArtwork(art, entry);
        if (entry.banner == null && entry.icon == null) activity.whenTileArtworkReady(() -> bindArtwork(art, entry));

        TextView label = text(entry.label, 14);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        label.setGravity(Gravity.CENTER);
        tile.addView(label, new LinearLayout.LayoutParams(-1, dp(30)));
        return tile;
    }

    private void bindArtwork(ImageView view, AppAdapter.Entry entry) {
        boolean banner = entry.banner != null;
        view.setImageDrawable(banner ? entry.banner : entry.icon);
        view.setScaleType(banner ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER);
        int horizontal = banner ? 0 : dp(16);
        int vertical = banner ? 0 : dp(12);
        view.setPadding(horizontal, vertical, horizontal, vertical);
    }

    private TextView text(CharSequence value, float size) {
        TextView text = new TextView(activity);
        text.setText(value);
        text.setTextColor(0xFFF0F7FF);
        text.setTextSize(size);
        return text;
    }

    private GradientDrawable frame(int fill, int stroke) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(fill);
        background.setCornerRadius(activity.getResources().getDimension(R.dimen.launcher_control_radius));
        background.setStroke(dp(1), stroke);
        return background;
    }

    private int dp(float value) {
        return Math.round(value * density);
    }
}
