package com.example.mp3.ui.view;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.media.audiofx.Visualizer;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import java.util.Random;

/**
 * Mirrored spectrum bars. Uses the real audio FFT when the microphone permission is granted
 * (required by Android's Visualizer API); otherwise shows a musical simulation.
 */
public class VisualizerView extends View implements com.example.mp3.gl.StageRenderer.LevelSource {

    private static final int BARS = 42;
    private final float[] level = new float[BARS];
    private final float[] target = new float[BARS];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Random rnd = new Random();
    private int c1 = 0xFF8B5CF6, c2 = 0xFFEC4899;
    private boolean playing;
    private Visualizer viz;
    private int session;
    private long lastSim;
    private float phase;
    private volatile boolean realData;
    private float shaderW;

    public VisualizerView(Context c, @Nullable AttributeSet a) {
        super(c, a);
    }

    public void setColors(int a, int b) {
        c1 = a;
        c2 = b;
        paint.setShader(null);
        invalidate();
    }

    public void setPlaying(boolean p) {
        playing = p;
        if (viz != null) {
            try {
                viz.setEnabled(p);
            } catch (Exception ignored) {
            }
        }
        postInvalidateOnAnimation();
    }

    /** Hooks up the real spectrum if permission allows. */
    public void attachSession(int sessionId, boolean wantReal) {
        if (!wantReal || ContextCompat.checkSelfPermission(getContext(), Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED || sessionId == 0) {
            releaseViz();
            return;
        }
        if (viz != null && session == sessionId) return;
        releaseViz();
        session = sessionId;
        try {
            viz = new Visualizer(sessionId);
            viz.setCaptureSize(Math.min(512, Visualizer.getCaptureSizeRange()[1]));
            viz.setDataCaptureListener(new Visualizer.OnDataCaptureListener() {
                @Override
                public void onWaveFormDataCapture(Visualizer v, byte[] w, int rate) {
                }

                @Override
                public void onFftDataCapture(Visualizer v, byte[] fft, int rate) {
                    onFft(fft);
                }
            }, Visualizer.getMaxCaptureRate() / 2, false, true);
            viz.setEnabled(playing);
        } catch (Throwable t) {
            viz = null;
        }
    }

    private void onFft(byte[] fft) {
        int n = fft.length / 2;
        boolean any = false;
        for (int i = 0; i < BARS; i++) {
            // logarithmic bucket mapping, bass on the left
            int from = (int) Math.max(1, Math.pow(n, i / (float) BARS));
            int to = (int) Math.max(from + 1, Math.pow(n, (i + 1) / (float) BARS));
            float sum = 0;
            for (int k = from; k < to && k < n; k++) {
                float re = fft[2 * k], im = fft[2 * k + 1];
                sum = Math.max(sum, (float) Math.hypot(re, im));
            }
            float db = (float) (Math.log10(1 + sum) / 2.2);
            target[i] = Math.min(1f, db);
            if (target[i] > 0.05f) any = true;
        }
        realData = any;
    }

    /** Copies the smoothed spectrum (used by the 3D stage). */
    @Override
    public boolean copyLevels(float[] out) {
        if (getVisibility() != VISIBLE || !isAttachedToWindow()) return false;
        int n = Math.min(out.length, BARS);
        for (int i = 0; i < n; i++) out[i] = playing ? Math.max(level[i], target[i] * 0.6f) : level[i];
        return true;
    }

    private void releaseViz() {
        if (viz != null) {
            try {
                viz.setEnabled(false);
                viz.release();
            } catch (Throwable ignored) {
            }
        }
        viz = null;
        session = 0;
        realData = false;
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        releaseViz();
    }

    private void simulate() {
        long now = System.currentTimeMillis();
        if (now - lastSim < 90) return;
        lastSim = now;
        phase += 0.35f;
        float beat = (float) Math.pow(Math.max(0, Math.sin(phase * 1.3)), 6);
        for (int i = 0; i < BARS; i++) {
            float x = i / (float) BARS;
            float bassShape = (float) Math.exp(-x * 1.6) * 0.7f + 0.3f;
            float wave = (float) (0.5 + 0.5 * Math.sin(phase + i * 0.55));
            target[i] = Math.min(1f, bassShape * (0.45f + 0.55f * rnd.nextFloat() + 0.35f * beat) * (0.6f + 0.5f * wave));
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if ((paint.getShader() == null || shaderW != w) && w > 0) {
            shaderW = w;
            paint.setShader(new LinearGradient(0, 0, w, 0, c1, c2, Shader.TileMode.CLAMP));
        }
        if (playing && !realData) simulate();
        boolean moving = false;
        float gap = w / BARS * 0.38f;
        float bw = w / BARS - gap;
        float mid = h / 2f;
        for (int i = 0; i < BARS; i++) {
            float t = playing ? target[i] : 0.02f;
            float speed = t > level[i] ? 0.45f : 0.12f;
            level[i] += (t - level[i]) * speed;
            if (Math.abs(t - level[i]) > 0.003f) moving = true;
            float bh = Math.max(bw, level[i] * h * 0.95f);
            float x = i * (bw + gap) + gap / 2f;
            r.set(x, mid - bh / 2f, x + bw, mid + bh / 2f);
            paint.setAlpha((int) (110 + 145 * Math.min(1f, level[i] * 1.4f)));
            c.drawRoundRect(r, bw / 2f, bw / 2f, paint);
        }
        if (playing || moving) postInvalidateOnAnimation();
    }
}
