package com.example.mp3.ui.view;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.Nullable;

/** Interactive graphic equalizer: draggable band handles joined by a smooth glowing curve. */
public class EqView extends View {

    public interface Listener {
        void onBand(int band, int level);
    }

    private int bands = 5;
    private int min = -1500, max = 1500;
    private float[] levels = new float[5];
    private float[] shown = new float[5];
    private String[] labels = {"60", "230", "910", "3.6k", "14k"};
    private int active = -1;
    private boolean enabled = true;
    private int c1 = 0xFF8B5CF6, c2 = 0xFFEC4899;
    private Listener listener;

    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path(), area = new Path();
    private ValueAnimator anim;

    public EqView(Context c, @Nullable AttributeSet a) {
        super(c, a);
        float d = getResources().getDisplayMetrics().density;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(3 * d);
        line.setStrokeCap(Paint.Cap.ROUND);
        // printed on the ivory glass of the radio: ink scale, cinnabar curve, brass knobs
        grid.setColor(0x33241C15);
        grid.setStrokeWidth(d);
        text.setColor(0xFF6A5A48);
        text.setTextSize(11.5f * d);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(com.example.mp3.util.Fonts.label(c, false));
        text.setLetterSpacing(0.06f);
        knob.setColor(0xFFC9A45C);
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public void setColors(int a, int b) {
        c1 = a;
        c2 = b;
        invalidate();
    }

    public void setEqEnabled(boolean e) {
        enabled = e;
        setAlpha(e ? 1f : 0.45f);
    }

    public void setup(int bands, int min, int max, String[] labels) {
        this.bands = bands;
        this.min = min;
        this.max = max;
        this.labels = labels;
        levels = new float[bands];
        shown = new float[bands];
        invalidate();
    }

    /** Animates handles to new levels (e.g. when a preset is chosen). */
    public void setLevels(int[] lv) {
        final float[] from = shown.clone();
        for (int i = 0; i < bands && i < lv.length; i++) levels[i] = lv[i];
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(380);
        anim.addUpdateListener(v -> {
            float t = (float) v.getAnimatedValue();
            for (int i = 0; i < bands; i++) shown[i] = from[i] + (levels[i] - from[i]) * t;
            invalidate();
        });
        anim.start();
    }

    private float pad() {
        return getResources().getDisplayMetrics().density * 22;
    }

    private float xOf(int i) {
        float p = pad();
        return p + (getWidth() - 2 * p) * (bands == 1 ? 0.5f : i / (float) (bands - 1));
    }

    private float yOf(float level) {
        float top = pad(), bottom = getHeight() - pad() * 1.6f;
        float t = (level - min) / (float) (max - min);
        return bottom - t * (bottom - top);
    }

    private float levelOf(float y) {
        float top = pad(), bottom = getHeight() - pad() * 1.6f;
        float t = (bottom - y) / (bottom - top);
        t = Math.max(0, Math.min(1, t));
        return min + t * (max - min);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!enabled) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                float best = Float.MAX_VALUE;
                for (int i = 0; i < bands; i++) {
                    float d = Math.abs(e.getX() - xOf(i));
                    if (d < best) {
                        best = d;
                        active = i;
                    }
                }
                getParent().requestDisallowInterceptTouchEvent(true);
                // fall through
            case MotionEvent.ACTION_MOVE:
                if (active >= 0) {
                    float lv = levelOf(e.getY());
                    if (Math.abs(lv) < (max - min) * 0.03f) lv = 0; // snap to 0 dB
                    levels[active] = lv;
                    shown[active] = lv;
                    invalidate();
                    if (listener != null) listener.onBand(active, Math.round(lv));
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                active = -1;
                invalidate();
                return true;
        }
        return super.onTouchEvent(e);
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float zero = yOf(0);
        // grid
        for (int i = 0; i < bands; i++) c.drawLine(xOf(i), pad(), xOf(i), h - pad() * 1.6f, grid);
        c.drawLine(pad() * 0.5f, zero, w - pad() * 0.5f, zero, grid);
        // curve
        path.reset();
        float px = xOf(0), py = yOf(shown[0]);
        path.moveTo(pad() * 0.3f, py);
        path.lineTo(px, py);
        for (int i = 1; i < bands; i++) {
            float x = xOf(i), y = yOf(shown[i]);
            float mx = (px + x) / 2f;
            path.cubicTo(mx, py, mx, y, x, y);
            px = x;
            py = y;
        }
        path.lineTo(w - pad() * 0.3f, py);
        area.set(path);
        area.lineTo(w - pad() * 0.3f, h - pad() * 1.6f);
        area.lineTo(pad() * 0.3f, h - pad() * 1.6f);
        area.close();
        fill.setShader(null);
        fill.setColor((c2 & 0x00FFFFFF) | 0x40000000);
        c.drawPath(area, fill);
        line.setShader(null);
        line.setColor(c1);
        c.drawPath(path, line);
        // knobs + labels
        float d = getResources().getDisplayMetrics().density;
        for (int i = 0; i < bands; i++) {
            float x = xOf(i), y = yOf(shown[i]);
            float kr = (i == active ? 11 : 8.5f) * d;
            knob.setStyle(Paint.Style.FILL);
            knob.setColor(i == active ? c2 : 0xFFC9A45C);
            c.drawCircle(x, y, kr, knob);
            knob.setStyle(Paint.Style.STROKE);
            knob.setStrokeWidth(1.5f * d);
            knob.setColor(0xFF241C15);
            c.drawCircle(x, y, kr, knob);
            c.drawCircle(x, y, kr * 0.35f, knob);
            knob.setStyle(Paint.Style.FILL);
            text.setColor(i == active ? 0xFF241C15 : 0xFF6A5A48);
            c.drawText(labels.length > i ? labels[i] : "", x, h - pad() * 0.45f, text);
            if (i == active) {
                String db = String.format(java.util.Locale.US, "%+.1f dB", shown[i] / 100f);
                c.drawText(db, x, y - 16 * d, text);
            }
        }
    }
}
