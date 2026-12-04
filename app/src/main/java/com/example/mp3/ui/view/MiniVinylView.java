package com.example.mp3.ui.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.SweepGradient;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

import androidx.annotation.Nullable;

/** A small spinning record with a cinnabar label, used in the mini player and lists. */
public class MiniVinylView extends View {

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ValueAnimator spin;
    private float angle;
    private int labelColor = 0xFFB8432F;
    private SweepGradient sheen;
    private float sheenKey = -1;

    public MiniVinylView(Context c, @Nullable AttributeSet a) {
        super(c, a);
        spin = ValueAnimator.ofFloat(0f, 360f);
        spin.setDuration(4000);
        spin.setRepeatCount(ValueAnimator.INFINITE);
        spin.setInterpolator(new LinearInterpolator());
        spin.addUpdateListener(v -> {
            angle = (float) v.getAnimatedValue();
            invalidate();
        });
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public void setLabelColor(int c) {
        labelColor = c;
        invalidate();
    }

    public void setPlaying(boolean playing) {
        if (playing) {
            if (spin.isPaused()) spin.resume();
            else if (!spin.isStarted()) spin.start();
        } else if (spin.isStarted()) {
            spin.pause();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (spin.isStarted()) spin.pause();
    }

    @Override
    protected void onDraw(Canvas c) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(cx, cy);
        if (sheenKey != r) {
            sheenKey = r;
            sheen = new SweepGradient(cx, cy,
                    new int[]{0x00FFFFFF, 0x26FFFFFF, 0x00FFFFFF, 0x00FFFFFF, 0x1FFFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.1f, 0.22f, 0.5f, 0.6f, 0.72f});
        }
        c.save();
        c.rotate(angle, cx, cy);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF19140F);
        c.drawCircle(cx, cy, r, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(0.8f, r / 40f));
        for (float f = 0.45f; f < 0.97f; f += 0.07f) {
            p.setColor(0x22FFFFFF);
            c.drawCircle(cx, cy, r * f, p);
        }
        p.setStyle(Paint.Style.FILL);
        p.setColor(labelColor);
        c.drawCircle(cx, cy, r * 0.34f, p);
        p.setColor(0xFFF3E6CC);
        c.drawRect(cx - r * 0.2f, cy - r * 0.04f, cx + r * 0.2f, cy - r * 0.01f, p);
        p.setColor(0xFFD9D0BF);
        c.drawCircle(cx, cy, Math.max(1.2f, r * 0.06f), p);
        c.restore();
        p.setShader(sheen);
        c.drawCircle(cx, cy, r, p);
        p.setShader(null);
    }
}
