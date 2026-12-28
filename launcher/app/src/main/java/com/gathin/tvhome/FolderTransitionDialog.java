package com.gathin.tvhome;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.core.view.OneShotPreDrawListener;

/** A folder window that expands from its Home tile and returns to it on Back. */
final class FolderTransitionDialog extends Dialog {
    private final Rect origin;
    private final Bitmap snapshot;
    private final boolean motion;
    private View content, frost;
    private float fromX, fromY, fromScale;
    private boolean prepared, closing;

    FolderTransitionDialog(Context context, View scene, View anchor, boolean animate) {
        super(context);
        snapshot = SceneFrost.capture(scene);
        origin = new Rect();
        if (anchor != null && anchor.isShown()) {
            int[] position = new int[2];
            anchor.getLocationOnScreen(position);
            origin.set(position[0], position[1], position[0] + anchor.getWidth(), position[1] + anchor.getHeight());
        }
        motion = animate && android.animation.ValueAnimator.areAnimatorsEnabled() && !origin.isEmpty();
    }

    void present(View panel, int width) {
        content = panel;
        FrameLayout scene = new FrameLayout(getContext());
        ImageView backdrop = new ImageView(getContext());
        backdrop.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        backdrop.setBackgroundColor(0x99112133);
        if (snapshot != null) {
            backdrop.setImageBitmap(snapshot);
            backdrop.setScaleType(ImageView.ScaleType.FIT_XY);
            backdrop.setColorFilter(0x4818273B);
        }
        backdrop.setOnClickListener(v -> dismiss());
        backdrop.setFocusable(false);
        frost = backdrop;
        scene.addView(backdrop, new FrameLayout.LayoutParams(-1, -1));
        scene.addView(panel, new FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        setContentView(scene);
        Window window = getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setWindowAnimations(0);
        if (motion) {
            content.setAlpha(0f);
            frost.setAlpha(0f);
            OneShotPreDrawListener.add(panel, this::enter);
        }
        show();
        window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
    }

    private void enter() {
        if (closing) return;
        int[] position = new int[2];
        content.getLocationOnScreen(position);
        fromX = origin.exactCenterX() - position[0] - content.getWidth() / 2f;
        fromY = origin.exactCenterY() - position[1] - content.getHeight() / 2f;
        fromScale = Math.min(0.85f, Math.min(origin.width() / (float) content.getWidth(),
                origin.height() / (float) content.getHeight()));
        prepared = true;
        content.setTranslationX(fromX);
        content.setTranslationY(fromY);
        content.setScaleX(fromScale);
        content.setScaleY(fromScale);
        content.animate().alpha(1f).translationX(0f).translationY(0f).scaleX(1f).scaleY(1f)
                .setDuration(225).setInterpolator(new DecelerateInterpolator(1.6f)).start();
        frost.animate().alpha(1f).setDuration(190).start();
    }

    @Override public void dismiss() {
        leave(null);
    }

    void leave(Runnable after) {
        if (closing) return;
        closing = true;
        Runnable finish = () -> {
            super.dismiss();
            if (after != null) after.run();
        };
        if (!prepared || !isShowing()) {
            finish.run();
            return;
        }
        content.animate().cancel();
        frost.animate().cancel();
        content.animate().alpha(0f).translationX(fromX).translationY(fromY).scaleX(fromScale).scaleY(fromScale)
                .setDuration(180).setInterpolator(new DecelerateInterpolator())
                .withEndAction(finish).start();
        frost.animate().alpha(0f).setDuration(180).start();
    }

    @Override public void onBackPressed() {
        dismiss();
    }
}
