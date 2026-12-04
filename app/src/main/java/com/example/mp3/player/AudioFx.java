package com.example.mp3.player;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;
import android.media.audiofx.LoudnessEnhancer;
import android.media.audiofx.Virtualizer;

/** Equalizer, bass boost, 3D virtualizer and loudness, persisted across sessions. */
public final class AudioFx {

    /** Custom presets (millibels for 5 standard bands, rescaled to the device's bands). */
    public static final String[] PRESET_NAMES = {"Phẳng", "Bass", "Pop", "Rock", "Jazz", "Cổ điển",
            "Vocal", "Điện tử", "Lofi"};
    private static final int[][] PRESETS = {
            {0, 0, 0, 0, 0},
            {600, 400, 0, 0, 100},
            {-100, 200, 400, 200, -100},
            {450, 200, -100, 250, 450},
            {300, 150, -150, 200, 350},
            {400, 250, -100, 250, 400},
            {-200, 0, 400, 300, 0},
            {500, 300, 0, 200, 500},
            {300, 100, -100, -300, -500},
    };

    private final SharedPreferences sp;
    private Equalizer eq;
    private BassBoost bass;
    private Virtualizer virt;
    private LoudnessEnhancer loud;
    private int session;

    AudioFx(Context c) {
        sp = c.getSharedPreferences("aurora_fx", Context.MODE_PRIVATE);
    }

    void attach(int sessionId) {
        if (sessionId == session && eq != null) return;
        release();
        session = sessionId;
        try {
            eq = new Equalizer(0, sessionId);
        } catch (Throwable ignored) {
            eq = null;
        }
        try {
            bass = new BassBoost(0, sessionId);
        } catch (Throwable ignored) {
            bass = null;
        }
        try {
            virt = new Virtualizer(0, sessionId);
        } catch (Throwable ignored) {
            virt = null;
        }
        try {
            loud = new LoudnessEnhancer(sessionId);
        } catch (Throwable ignored) {
            loud = null;
        }
        applyAll();
    }

    private void release() {
        try {
            if (eq != null) eq.release();
            if (bass != null) bass.release();
            if (virt != null) virt.release();
            if (loud != null) loud.release();
        } catch (Throwable ignored) {
        }
        eq = null;
        bass = null;
        virt = null;
        loud = null;
    }

    private void applyAll() {
        boolean on = enabled();
        try {
            if (eq != null) {
                for (short b = 0; b < eq.getNumberOfBands(); b++) {
                    eq.setBandLevel(b, (short) bandLevel(b));
                }
                eq.setEnabled(on);
            }
            if (bass != null) {
                bass.setStrength((short) bassStrength());
                bass.setEnabled(on && bassStrength() > 0);
            }
            if (virt != null) {
                virt.setStrength((short) virtStrength());
                virt.setEnabled(on && virtStrength() > 0);
            }
            if (loud != null) {
                loud.setTargetGain(loudness());
                loud.setEnabled(on && loudness() > 0);
            }
        } catch (Throwable ignored) {
        }
    }

    public boolean available() {
        return eq != null;
    }

    public boolean enabled() {
        return sp.getBoolean("on", false);
    }

    public void setEnabled(boolean on) {
        sp.edit().putBoolean("on", on).apply();
        applyAll();
    }

    public int bands() {
        return eq == null ? 5 : eq.getNumberOfBands();
    }

    public int[] range() {
        if (eq == null) return new int[]{-1500, 1500};
        short[] r = eq.getBandLevelRange();
        return new int[]{r[0], r[1]};
    }

    /** Centre frequency in Hz. */
    public int centerFreq(int band) {
        if (eq == null) return new int[]{60, 230, 910, 3600, 14000}[Math.min(band, 4)];
        return eq.getCenterFreq((short) band) / 1000;
    }

    public int bandLevel(int band) {
        return sp.getInt("b" + band, 0);
    }

    public void setBandLevel(int band, int mB) {
        sp.edit().putInt("b" + band, mB).putInt("preset", -1).apply();
        try {
            if (eq != null) eq.setBandLevel((short) band, (short) mB);
        } catch (Throwable ignored) {
        }
    }

    public int preset() {
        return sp.getInt("preset", 0);
    }

    public void usePreset(int p) {
        int n = bands();
        int[] src = PRESETS[p];
        int[] r = range();
        SharedPreferences.Editor e = sp.edit();
        for (int b = 0; b < n; b++) {
            float pos = n == 1 ? 0 : b * 4f / (n - 1);
            int lo = (int) Math.floor(pos), hi = Math.min(4, lo + 1);
            float t = pos - lo;
            int v = Math.round(src[lo] * (1 - t) + src[hi] * t);
            v = Math.max(r[0], Math.min(r[1], v));
            e.putInt("b" + b, v);
        }
        e.putInt("preset", p).apply();
        applyAll();
    }

    public int bassStrength() {
        return sp.getInt("bass", 0);
    }

    public void setBassStrength(int v) {
        sp.edit().putInt("bass", v).apply();
        applyAll();
    }

    public int virtStrength() {
        return sp.getInt("virt", 0);
    }

    public void setVirtStrength(int v) {
        sp.edit().putInt("virt", v).apply();
        applyAll();
    }

    /** Gain in mB (0..1500). */
    public int loudness() {
        return sp.getInt("loud", 0);
    }

    public void setLoudness(int v) {
        sp.edit().putInt("loud", v).apply();
        applyAll();
    }
}
