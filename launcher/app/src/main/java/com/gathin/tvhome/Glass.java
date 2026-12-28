package com.gathin.tvhome;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.PopupWindow;
import android.widget.TextView;

/**
 * The look full-screen panels share (Recently opened, Continue watching, pickers): Home's frost behind a dark
 * veil, glass pills that turn white with dark ink when focused.
 */
final class Glass {
    static final int INK = 0xFF0B1220;

    private Glass() {}

    /** Put the shadow on the popup window so it can extend outside the clipped glass panel. */
    static PopupWindow menuPopup(View panel, int width, int height) {
        PopupWindow popup = new PopupWindow(panel, width, height, true);
        popup.setBackgroundDrawable(menuShadowBackground(panel));
        popup.setElevation(menuElevation(panel));
        popup.setOutsideTouchable(true);
        popup.setAnimationStyle(0);
        panel.setElevation(0f);
        return popup;
    }

    static ColorDrawable menuShadowBackground(View panel) {
        float radius = panel.getResources().getDimension(R.dimen.launcher_panel_radius);
        return new ColorDrawable(Color.TRANSPARENT) {
            @Override public void getOutline(Outline outline) {
                outline.setRoundRect(getBounds(), radius);
                outline.setAlpha(1f);
            }
        };
    }

    static float menuElevation(View panel) {
        return dp(panel.getContext(), 16);
    }

    /** Home's current frost stretched over the screen under a veil, or the veil over near-black before one exists. */
    static FrameLayout backdrop(Context context, int veil) {
        FrameLayout root = new FrameLayout(context);
        root.setBackgroundColor(0xFF0A0E16);
        Bitmap frost = QuickSettingsActivity.frost;
        if (frost != null) {
            ImageView image = new ImageView(context);
            BitmapDrawable soft = new BitmapDrawable(context.getResources(), frost);
            soft.setFilterBitmap(true);
            image.setImageDrawable(soft);
            image.setScaleType(ImageView.ScaleType.FIT_XY);
            image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            root.addView(image, new FrameLayout.LayoutParams(-1, -1));
        }
        View shade = new View(context);
        shade.setBackgroundColor(veil);
        root.addView(shade, new FrameLayout.LayoutParams(-1, -1));
        return root;
    }

    /** A rounded glass pill with a label: white with dark text when focused. */
    static TextView pill(Context context, CharSequence label) {
        TextView pill = new TextView(context);
        pill.setText(label);
        pill.setTextSize(15);
        pill.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        pill.setTextColor(ink());
        pill.setGravity(Gravity.CENTER);
        pill.setSingleLine(true);
        pill.setFocusable(true);
        pill.setPadding(dp(context, 20), 0, dp(context, 20), 0);
        pill.setBackground(focusWhite(context, 22, 0x2EFFFFFF, 0x38FFFFFF));
        return pill;
    }

    /**
     * A centred glass sheet over Home's frost: a title, an optional message, then {@code body}'s rows or buttons.
     * Back closes it. Returned shown, so callers can dismiss it from a row.
     */
    static android.app.Dialog sheet(android.app.Activity activity, CharSequence title, CharSequence message,
                                    android.view.View body) {
        android.app.Dialog dialog = new QuietDialog(activity);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        FrameLayout root = backdrop(activity, 0xA6050810);
        android.widget.LinearLayout card = new android.widget.LinearLayout(activity);
        card.setOrientation(android.widget.LinearLayout.VERTICAL);
        card.setPadding(dp(activity, 24), dp(activity, 22), dp(activity, 24), dp(activity, 20));
        card.setBackground(rounded(activity, 0xE6141B26, 0x33FFFFFF, 28));
        card.setElevation(menuElevation(card));
        TextView heading = new TextView(activity);
        heading.setText(title);
        heading.setTextSize(22);
        heading.setTextColor(Color.WHITE);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        heading.setPadding(dp(activity, 6), 0, 0, dp(activity, message == null ? 12 : 6));
        card.addView(heading);
        if (message != null) {
            TextView note = new TextView(activity);
            note.setText(message);
            note.setTextSize(15);
            note.setTextColor(0xB3FFFFFF);
            note.setLineSpacing(dp(activity, 2), 1f);
            note.setPadding(dp(activity, 6), 0, 0, dp(activity, 18));
            card.addView(note);
        }
        android.widget.ScrollView scroller = new android.widget.ScrollView(activity);
        scroller.setVerticalScrollBarEnabled(false);
        scroller.addView(body);
        card.addView(scroller, new android.widget.LinearLayout.LayoutParams(-1, -2));
        int height = activity.getResources().getDisplayMetrics().heightPixels;
        root.addView(card, new FrameLayout.LayoutParams(dp(activity, 520), -2, Gravity.CENTER));
        card.setMinimumHeight(0);
        scroller.getLayoutParams().height = -2;
        card.post(() -> {
            int max = height - dp(activity, 160);
            if (card.getHeight() > max) {
                scroller.getLayoutParams().height = max - (card.getHeight() - scroller.getHeight());
                scroller.requestLayout();
            }
        });
        dialog.setContentView(root);
        android.view.Window window = dialog.getWindow();
        window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        window.setWindowAnimations(0);
        dialog.show();
        window.setLayout(-1, -1);
        card.setAlpha(0f);
        card.setScaleX(0.96f);
        card.setScaleY(0.96f);
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f)).start();
        return dialog;
    }

    /** One row per choice, a tick on {@code checked} (or none for -1); picking closes the sheet. */
    static void choose(android.app.Activity activity, CharSequence title, CharSequence[] choices, int checked,
                       java.util.function.IntConsumer picked) {
        android.widget.LinearLayout rows = new android.widget.LinearLayout(activity);
        rows.setOrientation(android.widget.LinearLayout.VERTICAL);
        android.app.Dialog[] shown = new android.app.Dialog[1];
        android.view.View first = null;
        for (int i = 0; i < choices.length; i++) {
            final int which = i;
            android.widget.LinearLayout row = new android.widget.LinearLayout(activity);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setFocusable(true);
            row.setMinimumHeight(dp(activity, 52));
            row.setPadding(dp(activity, 16), 0, dp(activity, 16), 0);
            row.setBackground(focusWhite(activity, 16, Color.TRANSPARENT, 0));
            TextView name = new TextView(activity);
            name.setText(choices[i]);
            name.setTextSize(16);
            name.setTextColor(ink());
            name.setDuplicateParentStateEnabled(true);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(name, new android.widget.LinearLayout.LayoutParams(0, -2, 1));
            if (i == checked) {
                TextView tick = new TextView(activity);
                tick.setText("\u2713");
                tick.setTextSize(18);
                tick.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_focused}, {}},
                        new int[]{INK, 0xFF34C759}));
                tick.setDuplicateParentStateEnabled(true);
                row.addView(tick);
            }
            row.setOnClickListener(v -> {
                shown[0].dismiss();
                picked.accept(which);
            });
            rows.addView(row, new android.widget.LinearLayout.LayoutParams(-1, -2));
            if (first == null || i == checked) first = row;
        }
        shown[0] = sheet(activity, title, null, rows);
        if (first != null) first.requestFocus();
    }

    /** A question with Cancel and {@code yes}; Cancel has the focus, so OK by habit changes nothing. */
    static void confirm(android.app.Activity activity, CharSequence title, CharSequence message, CharSequence yes,
                        Runnable action) {
        android.widget.LinearLayout buttons = new android.widget.LinearLayout(activity);
        buttons.setGravity(Gravity.END);
        TextView cancel = pill(activity, activity.getText(android.R.string.cancel));
        TextView ok = pill(activity, yes);
        android.widget.LinearLayout.LayoutParams size = new android.widget.LinearLayout.LayoutParams(-2, dp(activity, 44));
        size.setMarginStart(dp(activity, 12));
        buttons.addView(cancel, new android.widget.LinearLayout.LayoutParams(-2, dp(activity, 44)));
        buttons.addView(ok, size);
        android.app.Dialog dialog = sheet(activity, title, message, buttons);
        cancel.setOnClickListener(v -> dialog.dismiss());
        ok.setOnClickListener(v -> {
            dialog.dismiss();
            action.run();
        });
        cancel.requestFocus();
    }

    /** A name to type: a glass field with the on-screen keyboard up, Save and Cancel. Empty is refused. */
    static void ask(android.app.Activity activity, CharSequence title, String initial, CharSequence hint, int maxLength,
                    java.util.function.Consumer<String> save) {
        android.widget.LinearLayout body = new android.widget.LinearLayout(activity);
        body.setOrientation(android.widget.LinearLayout.VERTICAL);
        android.widget.EditText input = new android.widget.EditText(activity);
        input.setSingleLine();
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(maxLength)});
        input.setText(initial);
        input.setHint(hint);
        input.setSelectAllOnFocus(true);
        input.setTextSize(18);
        input.setTextColor(Color.WHITE);
        input.setHintTextColor(0x80FFFFFF);
        input.setPadding(dp(activity, 18), 0, dp(activity, 18), 0);
        StateListDrawable field = new StateListDrawable();
        field.addState(new int[]{android.R.attr.state_focused}, rounded(activity, 0x33FFFFFF, Color.WHITE, 16));
        field.addState(new int[0], rounded(activity, 0x24FFFFFF, 0x38FFFFFF, 16));
        input.setBackground(field);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        body.addView(input, new android.widget.LinearLayout.LayoutParams(-1, dp(activity, 54)));
        android.widget.LinearLayout buttons = new android.widget.LinearLayout(activity);
        buttons.setGravity(Gravity.END);
        buttons.setPadding(0, dp(activity, 18), 0, 0);
        TextView cancel = pill(activity, activity.getText(android.R.string.cancel));
        TextView ok = pill(activity, activity.getText(R.string.save));
        android.widget.LinearLayout.LayoutParams size = new android.widget.LinearLayout.LayoutParams(-2, dp(activity, 44));
        size.setMarginStart(dp(activity, 12));
        buttons.addView(cancel, new android.widget.LinearLayout.LayoutParams(-2, dp(activity, 44)));
        buttons.addView(ok, size);
        body.addView(buttons);
        android.app.Dialog dialog = sheet(activity, title, null, body);
        dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        cancel.setOnClickListener(v -> dialog.dismiss());
        ok.setOnClickListener(v -> {
            String name = input.getText().toString().trim();
            if (name.isEmpty()) {
                input.setError(hint);
                return;
            }
            dialog.dismiss();
            save.accept(name);
        });
        input.setOnEditorActionListener((text, action, event) -> {
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_DONE) return false;
            ok.performClick();
            return true;
        });
        input.requestFocus();
        input.selectAll();
    }

    static StateListDrawable focusWhite(Context context, int radiusDp, int restFill, int restStroke) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, rounded(context, Color.WHITE, 0, radiusDp));
        states.addState(new int[0], rounded(context, restFill, restStroke, radiusDp));
        return states;
    }

    static GradientDrawable rounded(Context context, int fill, int stroke, int radiusDp) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(context, radiusDp));
        if (stroke != 0) shape.setStroke(Math.max(1, dp(context, 1)), stroke);
        return shape;
    }

    static ColorStateList ink() {
        return new ColorStateList(new int[][]{{android.R.attr.state_focused}, {}}, new int[]{INK, Color.WHITE});
    }

    static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
