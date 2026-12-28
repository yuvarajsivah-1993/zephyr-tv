package com.gathin.tvhome;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/** Reuses the softened Home scene in the moving dock without blurring the app tiles. */
final class SceneFrost {
    private final Bitmap bitmap;
    private final View root;
    private final BitmapShader shader;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Matrix matrix = new Matrix();
    private final int[] origin = new int[2];
    private final int[] gridOrigin = new int[2];
    private int width, height, offsetX, offsetY;

    SceneFrost(Bitmap bitmap, View root) {
        this.bitmap = bitmap;
        this.root = root;
        shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        paint.setShader(shader);
    }

    /** Freezes and softens the launcher, including its app tiles, at a small rendering size. */
    static Bitmap capture(View scene) {
        if (scene.getWidth() <= 0 || scene.getHeight() <= 0) return null;
        int width = Math.min(192, scene.getWidth());
        int height = Math.max(1, scene.getHeight() * width / scene.getWidth());
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(0xFF152338);
        canvas.scale(width / (float) scene.getWidth(), height / (float) scene.getHeight());
        try {
            scene.draw(canvas);
        } catch (IllegalArgumentException | IllegalStateException unsupportedDrawable) {
            bitmap.recycle();
            return null;
        }
        int[] colors = new int[width * height];
        bitmap.getPixels(colors, 0, width, 0, 0, width, height);
        for (int pass = 0; pass < 2; pass++) {
            colors = HeroArt.boxBlur(colors, width, height, 3, true);
            colors = HeroArt.boxBlur(colors, width, height, 3, false);
        }
        bitmap.setPixels(colors, 0, width, 0, 0, width, height);
        return bitmap;
    }

    void draw(Canvas canvas, View grid, RectF area, float radius) {
        root.getLocationInWindow(origin);
        grid.getLocationInWindow(gridOrigin);
        int x = origin[0] - gridOrigin[0], y = origin[1] - gridOrigin[1];
        if (width != root.getWidth() || height != root.getHeight() || offsetX != x || offsetY != y) {
            width = root.getWidth();
            height = root.getHeight();
            offsetX = x;
            offsetY = y;
            matrix.setScale(width / (float) bitmap.getWidth(), height / (float) bitmap.getHeight());
            matrix.postTranslate(x, y);
            shader.setLocalMatrix(matrix);
        }
        canvas.drawRoundRect(area, radius, radius, paint);
    }
}
