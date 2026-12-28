package com.gathin.tvhome;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;

/**
 * Frosted glass for dropdowns and menus without a live blur (Android 11 has none for apps): when the panel
 * opens, Home as it looks right then is captured small and blurred once; the panel draws the part of that
 * picture that lies behind it, under a dark tint, with a faint rim and a brighter top edge. One bitmap draw per
 * frame, made once per opening.
 */
final class FrostGlass extends Drawable {
    private final View host;
    private final Bitmap frost;
    private final float radius;
    private final Paint picture = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint tint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix matrix = new Matrix();
    private final RectF box = new RectF();
    private final int[] at = new int[2];
    private float sheenHeight = -1f;

    private FrostGlass(View host, Bitmap frost, float radius) {
        this.host = host;
        this.frost = frost;
        this.radius = radius;
        float density = host.getResources().getDisplayMetrics().density;
        if (frost != null) picture.setShader(new BitmapShader(frost, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        tint.setColor(frost != null ? 0x9E0C121B : 0xF00D121B);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(Math.max(1f, density));
        rim.setColor(0x38FFFFFF);
        sheen.setStyle(Paint.Style.STROKE);
        sheen.setStrokeWidth(Math.max(1f, density));
    }

    /** Gives {@code panel} the frosted look of {@code scene} (Home's root) as it is now. Call before showing it. */
    static void apply(View panel, View scene) {
        // The wallpaper is a hardware bitmap and cannot be drawn to a software snapshot canvas.
        Bitmap frost = QuickSettingsActivity.frost;
        if (frost == null) {
            Bitmap captured = SceneFrost.capture(scene);
            frost = captured == null ? null : SoftBlur.of(captured);
        }
        float radius = panel.getResources().getDimension(R.dimen.launcher_panel_radius);
        panel.setBackground(new FrostGlass(panel, frost, radius));
        panel.setClipToOutline(true);
        panel.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
    }

    @Override public void draw(Canvas canvas) {
        box.set(getBounds());
        if (frost != null) {
            // The capture covers the whole screen: scale it up to the screen and shift it by where this panel is.
            host.getLocationOnScreen(at);
            android.util.DisplayMetrics screen = host.getResources().getDisplayMetrics();
            matrix.setScale(screen.widthPixels / (float) frost.getWidth(), screen.heightPixels / (float) frost.getHeight());
            matrix.postTranslate(-at[0], -at[1]);
            picture.getShader().setLocalMatrix(matrix);
            canvas.drawRoundRect(box, radius, radius, picture);
        }
        canvas.drawRoundRect(box, radius, radius, tint);
        float inset = rim.getStrokeWidth() / 2f;
        box.inset(inset, inset);
        canvas.drawRoundRect(box, radius, radius, rim);
        // Light catching the top edge, fading out by a third of the way down.
        if (sheenHeight != box.height()) {
            sheenHeight = box.height();
            sheen.setShader(new LinearGradient(0, box.top, 0, box.top + sheenHeight / 3f, 0x4DFFFFFF, 0x00FFFFFF,
                    Shader.TileMode.CLAMP));
        }
        canvas.drawRoundRect(box, radius, radius, sheen);
    }

    @Override public void setAlpha(int alpha) {
        tint.setAlpha(alpha);
        picture.setAlpha(alpha);
    }

    @Override public void setColorFilter(ColorFilter filter) {
        picture.setColorFilter(filter);
    }

    @Override public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
