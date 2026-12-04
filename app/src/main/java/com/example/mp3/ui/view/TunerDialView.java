package com.example.mp3.ui.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.OvershootInterpolator;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The radio tuning scale of the home screen. Every playlist is a "station" on the
 * 88–108 scale; tapping (or dragging the needle to) a station selects it.
 * Drawn on the ivory glass, ink markings, one red needle. All text is upright.
 */
public class TunerDialView extends View {

    public interface Listener {
        void onStation(int index);
    }

    private final List<String> stations = new ArrayList<>();
    private int selected = 0;
    private float needle = -1; // x position of the needle
    private Listener listener;
    private ValueAnimator anim;

    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint num = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint name = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint red = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;

    public TunerDialView(Context c, @Nullable AttributeSet a) {
        super(c, a);
        d = getResources().getDisplayMetrics().density;
        ink.setColor(0xFF2B1D14);
        num.setColor(0xFF2B1D14);
        num.setTextSize(12.5f * d);
        num.setTypeface(com.example.mp3.util.Fonts.label(c, false));
        num.setTextAlign(Paint.Align.CENTER);
        name.setColor(0xFF2B1D14);
        name.setTextSize(12.5f * d);
        name.setTextAlign(Paint.Align.CENTER);
        red.setColor(0xFFB8432F);
        setClickable(true);
        setFocusable(true);
    }

    public void setStations(List<String> names, int sel) {
        stations.clear();
        stations.addAll(names);
        selected = Math.max(0, Math.min(sel, stations.size() - 1));
        needle = -1;
        setContentDescription(describe());
        invalidate();
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public int selected() {
        return selected;
    }

    private String describe() {
        return stations.isEmpty() ? "Mặt dò sóng" : "Đang chọn đài " + stations.get(selected);
    }

    private float x0() {
        return 16 * d;
    }

    private float x1() {
        return getWidth() - 16 * d;
    }

    private float fx(float f) {
        return x0() + (f - 88f) / 20f * (x1() - x0());
    }

    private float stationX(int i) {
        int n = stations.size();
        if (n <= 1) return fx(98f);
        float f = 89.6f + i * (104.8f - 89.6f) / (n - 1);
        return fx(f);
    }

    @Override
    protected void onDraw(Canvas c) {
        float base = 58 * d;
        // frequency numbers
        for (int f = 88; f <= 108; f += 4) {
            float x = fx(f);
            if (f == 88) x += 7 * d;
            if (f == 108) x -= 9 * d;
            c.drawText(String.valueOf(f), x, 20 * d, num);
        }
        // ticks
        ink.setStrokeWidth(Math.max(1f, d * 0.9f));
        for (int i = 0; i <= 40; i++) {
            float h = i % 4 == 0 ? 15 * d : i % 2 == 0 ? 9 * d : 5 * d;
            float x = fx(88 + i * 0.5f);
            c.drawLine(x, base - h, x, base, ink);
        }
        ink.setStrokeWidth(1.5f * d);
        c.drawLine(x0(), base, x1(), base, ink);
        // stations
        for (int i = 0; i < stations.size(); i++) {
            float x = stationX(i);
            c.drawCircle(x, base, 3.2f * d, ink);
            boolean sel = i == selected;
            name.setTypeface(com.example.mp3.util.Fonts.body(getContext(), sel));
            float y = (i % 2 == 0 ? 78 : 96) * d;
            String label = stations.get(i);
            float half = name.measureText(label) / 2f;
            float lx = Math.max(x0() + half - 6 * d, Math.min(x1() - half + 6 * d, x));
            c.drawText(label, lx, y, name);
        }
        // needle
        if (!stations.isEmpty()) {
            if (needle < 0) needle = stationX(selected);
            red.setStrokeWidth(2.5f * d);
            c.drawLine(needle, 26 * d, needle, 64 * d, red);
            c.drawCircle(needle, 26 * d, 4.5f * d, red);
        }
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        setMeasuredDimension(w, Math.round(108 * d));
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (stations.isEmpty()) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                if (anim != null) anim.cancel();
                needle = Math.max(x0(), Math.min(x1(), e.getX()));
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                needle = Math.max(x0(), Math.min(x1(), e.getX()));
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                int best = 0;
                float bd = Float.MAX_VALUE;
                for (int i = 0; i < stations.size(); i++) {
                    float dd = Math.abs(stationX(i) - needle);
                    if (dd < bd) {
                        bd = dd;
                        best = i;
                    }
                }
                select(best, true);
                if (e.getActionMasked() == MotionEvent.ACTION_UP) performClick();
                return true;
            }
        }
        return super.onTouchEvent(e);
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    /** Moves the needle to a station (with a small overshoot) and reports it. */
    public void select(int i, boolean notify) {
        selected = i;
        float from = needle < 0 ? stationX(i) : needle;
        float to = stationX(i);
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(from, to);
        anim.setDuration(380);
        anim.setInterpolator(new OvershootInterpolator(1.6f));
        anim.addUpdateListener(v -> {
            needle = (float) v.getAnimatedValue();
            invalidate();
        });
        anim.start();
        setContentDescription(describe());
        performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
        if (notify && listener != null) listener.onStation(i);
    }
}
