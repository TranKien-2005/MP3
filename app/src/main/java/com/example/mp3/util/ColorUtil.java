package com.example.mp3.util;

import android.graphics.Bitmap;
import android.graphics.Color;

/** Tiny palette extraction: finds a vivid and a dark colour from an image. */
public final class ColorUtil {

    private ColorUtil() {
    }

    /** @return {vibrant, secondary, dark} */
    public static int[] extract(Bitmap src) {
        if (src == null) return new int[]{0xFF8B5CF6, 0xFFEC4899, 0xFF1E1B4B};
        Bitmap b = Bitmap.createScaledBitmap(src, 32, 32, true);
        float[] hsv = new float[3];
        // hue histogram weighted by saturation * value
        float[] weight = new float[36];
        float[] sumS = new float[36], sumV = new float[36];
        float rs = 0, gs = 0, bs = 0;
        int n = 0;
        for (int y = 0; y < 32; y++) {
            for (int x = 0; x < 32; x++) {
                int c = b.getPixel(x, y);
                rs += Color.red(c);
                gs += Color.green(c);
                bs += Color.blue(c);
                n++;
                Color.colorToHSV(c, hsv);
                if (hsv[2] < 0.15f) continue;
                int bin = Math.min(35, (int) (hsv[0] / 10f));
                float w = hsv[1] * hsv[1] * hsv[2];
                weight[bin] += w;
                sumS[bin] += hsv[1] * w;
                sumV[bin] += hsv[2] * w;
            }
        }
        if (b != src) b.recycle();
        int best = -1, second = -1;
        for (int i = 0; i < 36; i++) {
            if (best < 0 || weight[i] > weight[best]) best = i;
        }
        for (int i = 0; i < 36; i++) {
            if (Math.abs(i - best) < 4 || Math.abs(i - best) > 32) continue;
            if (second < 0 || weight[i] > weight[second]) second = i;
        }
        int avg = Color.rgb((int) (rs / n), (int) (gs / n), (int) (bs / n));
        int vibrant;
        if (best < 0 || weight[best] < 2f) {
            // greyscale image: use a soft tint of the average
            Color.colorToHSV(avg, hsv);
            hsv[1] = Math.max(hsv[1], 0.25f);
            hsv[2] = 0.75f;
            vibrant = Color.HSVToColor(hsv);
        } else {
            vibrant = toColor(best, sumS[best] / weight[best], sumV[best] / weight[best]);
        }
        int sec;
        if (second >= 0 && weight[second] > 1f) {
            sec = toColor(second, sumS[second] / weight[second], sumV[second] / weight[second]);
        } else {
            Color.colorToHSV(vibrant, hsv);
            hsv[0] = (hsv[0] + 40) % 360;
            sec = Color.HSVToColor(hsv);
        }
        Color.colorToHSV(vibrant, hsv);
        hsv[2] = 0.22f;
        hsv[1] = Math.min(1f, hsv[1] * 0.9f + 0.1f);
        int dark = Color.HSVToColor(hsv);
        return new int[]{vibrant, sec, dark};
    }

    private static int toColor(int bin, float s, float v) {
        float[] hsv = {bin * 10 + 5, clamp(s, 0.45f, 0.95f), clamp(v, 0.7f, 1f)};
        return Color.HSVToColor(hsv);
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    public static int withAlpha(int c, float a) {
        return (c & 0x00FFFFFF) | ((int) (a * 255) << 24);
    }

    public static int darken(int c, float f) {
        float[] hsv = new float[3];
        Color.colorToHSV(c, hsv);
        hsv[2] *= f;
        return Color.HSVToColor(Color.alpha(c), hsv);
    }

    public static int blend(int a, int b, float t) {
        float it = 1 - t;
        return Color.argb(
                (int) (Color.alpha(a) * it + Color.alpha(b) * t),
                (int) (Color.red(a) * it + Color.red(b) * t),
                (int) (Color.green(a) * it + Color.green(b) * t),
                (int) (Color.blue(a) * it + Color.blue(b) * t));
    }
}
