package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

/**
 * A translucent glass slab: soft sheen fill, bright top specular, crisp rim and a faint outer glow.
 * One instance floats over the grid and is moved with spring animations between tiles.
 */
public class GlassView extends View {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint specular = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint separator = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint focusShadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float density;
    private final float glowInset;
    private float radius;
    private float focusGap;
    /** Glow colour as 0xRRGGBB: white normally, a festival's accent (diya gold) while a festive skin is on. */
    private int glowRgb = 0xFFFFFF;
    /** Glow strength: the white glow stays faint, a coloured one needs more alpha to read as warm light. */
    private int glowAlpha = 0x30;
    /** glass_style rim or halo: no sheen and no fill, only the crisp rim (and, for halo, a lighter outer glow). */
    private boolean flat;
    private boolean halo;
    private boolean drawFocusShadow;

    public GlassView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        glowInset = 6f * density;
        radius = 20f * density;
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(1.5f * density);
        rim.setColor(0xCCFFFFFF);
        separator.setStyle(Paint.Style.STROKE);
        separator.setColor(0xC0000000);
        glow.setStyle(Paint.Style.STROKE);
        // Cache the slab as a texture. The spring only changes translation, so the GPU can
        // move it without replaying clipPath and the glow on every frame. That path is
        // software-rendered on the MT5895 and is what makes the highlight crawl.
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    /** Tints the rim and the outer glow; 0 restores the plain white glass. */
    void setAccent(int argb) {
        if (argb == 0) {
            glowRgb = 0xFFFFFF;
            glowAlpha = 0x30;
            rim.setColor(focusGap > 0f ? 0xFFFFFFFF : 0xCCFFFFFF);
        } else {
            glowRgb = argb & 0xFFFFFF;
            glowAlpha = 0x70;
            // The rim is the accent lifted towards white, so the edge still reads as glass, not paint.
            int r = (((glowRgb >> 16) & 0xFF) + 255 * 2) / 3, g = (((glowRgb >> 8) & 0xFF) + 255 * 2) / 3,
                    b = ((glowRgb & 0xFF) + 255 * 2) / 3;
            rim.setColor(0xE6000000 | (r << 16) | (g << 8) | b);
        }
        invalidate();
    }

    /** One of Config's GLASS_* styles. */
    void setStyle(String style) {
        flat = Config.GLASS_RIM.equals(style) || Config.GLASS_HALO.equals(style);
        halo = Config.GLASS_HALO.equals(style);
        rim.setStrokeWidth((flat ? 2f : 1.5f) * density);
        invalidate();
    }

    float paddingAroundCard() {
        return glowInset + cardOutset();
    }

    private float cardOutset() {
        return focusGap > 0f ? focusGap + rim.getStrokeWidth() / 2f : 0f;
    }

    void setFocusGap(float px) {
        focusGap = px;
        separator.setStrokeWidth(px);
        setAccent(0);
    }

    void setCardRadius(float px) {
        setRadius(px + cardOutset());
    }

    void setRadius(float px) {
        radius = px;
        invalidate();
    }

    void setFocusShadow(boolean enabled) {
        drawFocusShadow = enabled;
        focusShadow.setStyle(Paint.Style.STROKE);
        focusShadow.setStrokeWidth(density);
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        fill.setShader(new LinearGradient(0, 0, 0, h, 0x3DFFFFFF, 0x12FFFFFF, Shader.TileMode.CLAMP));
        specular.setShader(new LinearGradient(0, 0, 0, h * 0.45f, 0x66FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float inset = glowInset;
        rect.set(inset, inset, getWidth() - inset, getHeight() - inset);
        if (drawFocusShadow) {
            for (int ring = 6; ring >= 1; ring--) {
                float spread = ring * density * 0.75f;
                focusShadow.setColor((32 - ring * 4) << 24);
                canvas.drawRoundRect(rect.left - spread, rect.top, rect.right + spread,
                        rect.bottom + spread, radius + spread, radius + spread, focusShadow);
            }
        }

        // Outer glow: thin rings across the inset, each a little fainter, so it fades out smoothly. Three wide
        // strokes left visible bands once the glow took an app's colour at a stronger alpha. The hardware layer
        // caches the result, so the rings cost one draw, not one per frame of the spring.
        if (!flat || halo) {
            int rings = 12;
            float step = inset / rings;
            int alpha = flat ? glowAlpha / 2 : glowAlpha;
            glow.setStrokeWidth(step + 0.5f);
            for (int i = 0; i < rings; i++) {
                float o = step * (i + 0.5f);
                float t = 1f - (float) i / rings;
                glow.setColor(Math.round(alpha * t) << 24 | glowRgb);
                canvas.drawRoundRect(rect.left - o, rect.top - o, rect.right + o, rect.bottom + o, radius + o, radius + o, glow);
            }
        }
        if (!flat) {
            canvas.drawRoundRect(rect, radius, radius, fill);

            // Keep the rectangular clip on the GPU and let the round rect shape the upper corners.
            canvas.save();
            canvas.clipRect(rect.left, rect.top, rect.right, rect.top + rect.height() * 0.45f);
            canvas.drawRoundRect(rect, radius, radius, specular);
            canvas.restore();
        }

        // A dark separator keeps the rim visible around both white tiles and bright wallpapers.
        if (focusGap > 0f) {
            float separatorInset = (rim.getStrokeWidth() + focusGap) / 2f;
            float separatorRadius = radius - separatorInset;
            rect.inset(separatorInset, separatorInset);
            canvas.drawRoundRect(rect, separatorRadius, separatorRadius, separator);
            rect.inset(-separatorInset, -separatorInset);
        }
        canvas.drawRoundRect(rect, radius, radius, rim);
    }
}
