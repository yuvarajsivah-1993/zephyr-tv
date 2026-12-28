package com.gathin.tvhome;

import android.graphics.Bitmap;

/**
 * A smooth frosted copy of a picture, made once per picture: shrunk to a small size, blurred with three box
 * passes (close to a Gaussian), then drawn stretched with filtering. Stretching a tiny sample alone showed its
 * pixels as soft blocks across a TV; blurring it first leaves an even, glassy wash at the same drawing cost.
 */
final class SoftBlur {
    private static final int WIDTH = 160;
    private static final int RADIUS = 5;

    private SoftBlur() {}

    static Bitmap of(Bitmap source) {
        int width = Math.min(WIDTH, source.getWidth());
        int height = Math.max(1, Math.round(width * source.getHeight() / (float) source.getWidth()));
        Bitmap small = Bitmap.createScaledBitmap(source, width, height, true);
        int[] pixels = new int[width * height];
        small.getPixels(pixels, 0, width, 0, 0, width, height);
        int[] scratch = new int[pixels.length];
        for (int pass = 0; pass < 3; pass++) {
            boxBlur(pixels, scratch, width, height, RADIUS, true);
            boxBlur(scratch, pixels, width, height, RADIUS, false);
        }
        Bitmap blurred = small.isMutable() && small != source ? small
                : Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        blurred.setPixels(pixels, 0, width, 0, 0, width, height);
        return blurred;
    }

    /** One box pass along rows ({@code horizontal}) or columns, edges clamped, written from {@code in} to {@code out}. */
    private static void boxBlur(int[] in, int[] out, int width, int height, int radius, boolean horizontal) {
        int lines = horizontal ? height : width, length = horizontal ? width : height;
        int span = radius * 2 + 1;
        for (int line = 0; line < lines; line++) {
            int a = 0, r = 0, g = 0, b = 0;
            for (int i = -radius; i <= radius; i++) {
                int p = in[index(line, clamp(i, length), width, horizontal)];
                a += p >>> 24; r += (p >> 16) & 0xFF; g += (p >> 8) & 0xFF; b += p & 0xFF;
            }
            for (int i = 0; i < length; i++) {
                out[index(line, i, width, horizontal)] = ((a / span) << 24) | ((r / span) << 16) | ((g / span) << 8) | (b / span);
                int leaving = in[index(line, clamp(i - radius, length), width, horizontal)];
                int entering = in[index(line, clamp(i + radius + 1, length), width, horizontal)];
                a += (entering >>> 24) - (leaving >>> 24);
                r += ((entering >> 16) & 0xFF) - ((leaving >> 16) & 0xFF);
                g += ((entering >> 8) & 0xFF) - ((leaving >> 8) & 0xFF);
                b += (entering & 0xFF) - (leaving & 0xFF);
            }
        }
    }

    private static int index(int line, int i, int width, boolean horizontal) {
        return horizontal ? line * width + i : i * width + line;
    }

    private static int clamp(int i, int length) {
        return i < 0 ? 0 : i >= length ? length - 1 : i;
    }
}
