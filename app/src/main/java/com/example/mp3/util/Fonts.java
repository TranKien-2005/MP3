package com.example.mp3.util;

import android.content.Context;
import android.graphics.Typeface;

import androidx.core.content.res.ResourcesCompat;

import com.example.mp3.R;

/**
 * The three typefaces of the "Phòng nghe xưa" theme (bundled, SIL Open Font License):
 * Playfair Display for titles, Lora for reading text, Oswald for small caps labels and numbers.
 * Falls back to the system serif / condensed faces if a font cannot be loaded.
 */
public final class Fonts {

    private static Typeface display, body, label;

    private Fonts() {
    }

    private static Typeface load(Context c, int res, Typeface fallback) {
        try {
            Typeface t = ResourcesCompat.getFont(c.getApplicationContext(), res);
            return t != null ? t : fallback;
        } catch (Exception e) {
            return fallback;
        }
    }

    /** Playfair Display: song titles, headings, the nameplate. */
    public static Typeface display(Context c, boolean bold) {
        if (display == null) display = load(c, R.font.display, Typeface.SERIF);
        return Typeface.create(display, bold ? Typeface.BOLD : Typeface.NORMAL);
    }

    /** Lora: lists, lyrics and every reading line. */
    public static Typeface body(Context c, boolean bold) {
        if (body == null) body = load(c, R.font.body, Typeface.SERIF);
        return Typeface.create(body, bold ? Typeface.BOLD : Typeface.NORMAL);
    }

    /** Oswald: small caps labels, keys, frequencies, times. */
    public static Typeface label(Context c, boolean bold) {
        if (label == null) label = load(c, R.font.label, Typeface.create("sans-serif-condensed", Typeface.NORMAL));
        return Typeface.create(label, bold ? Typeface.BOLD : Typeface.NORMAL);
    }
}
