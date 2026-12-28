package com.gathin.tvhome;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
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
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

/**
 * An independent D-pad screen for the TV provider's unfinished titles, over Home's frost: glass header buttons,
 * cards that lift with a white ring when focused, and a slim progress line on each cover.
 */
final class TvContinueWatching extends QuietDialog {
    private static final int COLUMNS = 4;
    private final Context context;
    private final ScrollView scroller;
    private final LinearLayout rows;
    private final TextView status;
    private final TextView clear, restore;

    TvContinueWatching(Context context) {
        super(context);
        this.context = context;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        FrameLayout root = Glass.backdrop(context, 0x99050810);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(64), dp(48), dp(64), dp(26));
        root.addView(content, new FrameLayout.LayoutParams(-1, -1));
        TextView heading = text(30);
        heading.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        heading.setText(R.string.tv_continue_title);
        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, 0, 0, dp(18));
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        clear = headerAction(R.string.tv_continue_clear);
        restore = headerAction(R.string.tv_continue_restore);
        clear.setVisibility(View.GONE);
        restore.setVisibility(View.GONE);
        restore.setId(View.generateViewId());
        header.addView(restore);
        header.addView(clear);
        content.addView(header);
        status = text(18);
        status.setTextColor(0x99FFFFFF);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, dp(120), 0, 0);
        status.setNextFocusUpId(restore.getId());
        status.setText(R.string.tv_continue_loading);
        content.addView(status);
        scroller = new ScrollView(context);
        scroller.setClipToPadding(false);
        scroller.setVerticalScrollBarEnabled(false);
        rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        scroller.addView(rows);
        content.addView(scroller, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        Window window = getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setWindowAnimations(0);
    }

    void present() {
        show();
        getWindow().setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
    }

    void showCards(List<TvHomeCards.Card> cards, ExecutorService loader, Consumer<TvHomeCards.Card> launch,
                   boolean hasHidden, Runnable clearList, Runnable restoreList) {
        rows.removeAllViews();
        clear.setVisibility(cards.isEmpty() ? View.GONE : View.VISIBLE);
        restore.setVisibility(hasHidden ? View.VISIBLE : View.GONE);
        // No confirmation: cleared titles come back with Show hidden titles.
        clear.setOnClickListener(v -> clearList.run());
        restore.setOnClickListener(v -> restoreList.run());
        if (cards.isEmpty()) {
            status.setVisibility(View.VISIBLE);
            status.setText(hasHidden ? R.string.tv_continue_cleared : R.string.tv_continue_empty);
            status.setFocusable(hasHidden);
            if (hasHidden) status.requestFocus();
            return;
        }
        status.setFocusable(false);
        status.setVisibility(View.GONE);
        int fullWidth = context.getResources().getDisplayMetrics().widthPixels - dp(120);
        int cellWidth = fullWidth / COLUMNS;
        int artHeight = (cellWidth - dp(16)) * 9 / 16;
        LinearLayout row = null;
        for (int i = 0; i < cards.size(); i++) {
            if (i % COLUMNS == 0) {
                row = new LinearLayout(context);
                rows.addView(row, new LinearLayout.LayoutParams(-1, -2));
            }
            TvHomeCards.Card card = cards.get(i);
            LinearLayout cell = new LinearLayout(context);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setLayoutParams(new LinearLayout.LayoutParams(cellWidth, -2));
            cell.setPadding(dp(10), dp(10), dp(10), dp(14));
            cell.setFocusable(true);
            cell.setContentDescription(card.title);
            cell.setAlpha(0.8f);
            cell.setOnFocusChangeListener((v, focused) -> {
                float scale = focused ? 1.05f : 1f;
                v.animate().scaleX(scale).scaleY(scale).alpha(focused ? 1f : 0.8f).setDuration(150).start();
            });
            FrameLayout cover = new FrameLayout(context);
            cover.setBackground(round(0xFF1A2434, 0x1FFFFFFF));
            cover.setClipToOutline(true);
            cover.setDuplicateParentStateEnabled(true);
            StateListDrawable ring = new StateListDrawable();
            GradientDrawable lit = round(Color.TRANSPARENT, Color.WHITE);
            lit.setStroke(dp(3), Color.WHITE);
            ring.addState(new int[]{android.R.attr.state_focused}, lit);
            ring.addState(new int[0], new ColorDrawable(Color.TRANSPARENT));
            cover.setForeground(ring);
            ImageView image = new ImageView(context);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            cover.addView(image, new FrameLayout.LayoutParams(-1, -1));
            if (card.position > 0 && card.duration > 0) {
                // How far in, as a slim white line on a dark track along the cover's foot.
                FrameLayout track = new FrameLayout(context);
                track.setBackground(Glass.rounded(context, 0x80000000, 0, 2));
                View done = new View(context);
                done.setBackground(Glass.rounded(context, Color.WHITE, 0, 2));
                done.setPivotX(0f);
                done.setScaleX(Math.min(1f, card.position / (float) card.duration));
                track.addView(done, new FrameLayout.LayoutParams(-1, -1));
                FrameLayout.LayoutParams line = new FrameLayout.LayoutParams(-1, dp(4), Gravity.BOTTOM);
                line.setMargins(dp(12), 0, dp(12), dp(10));
                cover.addView(track, line);
            }
            cell.addView(cover, new LinearLayout.LayoutParams(-1, artHeight));
            TextView title = text(16);
            title.setText(card.title);
            title.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
            title.setPadding(dp(2), dp(10), 0, 0);
            title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            cell.addView(title);
            if (card.detail != null && !card.detail.isEmpty()) {
                TextView detail = text(13);
                detail.setText(card.detail);
                detail.setTextColor(0x99FFFFFF);
                detail.setPadding(dp(2), dp(2), 0, 0);
                detail.setSingleLine();
                detail.setEllipsize(android.text.TextUtils.TruncateAt.END);
                cell.addView(detail);
            }
            if (BuildConfig.ONEPLUS_TV) {
                int left = TvExperience.minutesLeft(card.position, card.duration);
                if (left > 0) {
                    TextView remaining = text(12);
                    remaining.setText(context.getString(R.string.watch_remaining, left));
                    cell.addView(remaining);
                }
                cell.setOnLongClickListener(v -> {
                    TvPreviewSettings.hideWatchCards(context, java.util.Collections.singleton(card.watchIdentity));
                    dismiss();
                    android.widget.Toast.makeText(context, "Hidden · Restore from Continue Watching",
                            android.widget.Toast.LENGTH_SHORT).show();
                    return true;
                });
            }
            cell.setOnClickListener(v -> launch.accept(card));
            row.addView(cell);
            if (i == 0) cell.post(cell::requestFocus);
            loader.execute(() -> {
                if (!image.isAttachedToWindow() && !isShowing()) return;
                android.graphics.Bitmap bitmap = TvHomeCards.artwork(context, card, false);
                if (bitmap != null) image.post(() -> image.setImageBitmap(bitmap));
            });
        }
    }

    private TextView headerAction(int label) {
        TextView button = Glass.pill(context, context.getText(label));
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-2, dp(44));
        size.setMarginStart(dp(12));
        button.setLayoutParams(size);
        button.setVisibility(View.GONE);
        return button;
    }

    private TextView text(int size) {
        TextView view = new TextView(context);
        view.setTextSize(size);
        view.setTextColor(0xFFF1F7FD);
        return view;
    }

    private GradientDrawable round(int color, int border) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setStroke(dp(1), border);
        shape.setCornerRadius(dp(14));
        return shape;
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
