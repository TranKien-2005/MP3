package com.example.mp3.ui.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import androidx.annotation.Nullable;

/**
 * Ledger-style bar chart printed on paper: square ink bars, the highlighted bar in
 * amber with an ink outline, values above, labels below, one baseline. Text is upright.
 */
public class BarChartView extends View {

    private float[] values = new float[0];
    private String[] labels = new String[0];
    private String[] valueLabels;
    private int highlight = -1;
    private float grow = 0f;
    private int c1 = 0xFFF5A524, c2 = 0xFF241C15;
    private int labelEvery = 1;
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    public BarChartView(Context c, @Nullable AttributeSet a) {
        super(c, a);
        float d = getResources().getDisplayMetrics().density;
        text.setTextSize(11f * d);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(com.example.mp3.util.Fonts.label(c, false));
        text.setLetterSpacing(0.06f);
        outline.setStyle(Paint.Style.STROKE);
        outline.setStrokeWidth(1.2f * d);
        outline.setColor(0xFF241C15);
    }

    /** @param highlightColor colour of the highlighted bar, @param inkColor colour of the others */
    public void setColors(int highlightColor, int inkColor) {
        c1 = highlightColor;
        c2 = inkColor;
        invalidate();
    }

    public void setValueLabels(String[] v) {
        valueLabels = v;
        invalidate();
    }

    public void setData(float[] v, String[] l, int highlight, int labelEvery) {
        values = v;
        labels = l;
        this.highlight = highlight;
        this.labelEvery = Math.max(1, labelEvery);
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(900);
        a.setStartDelay(150);
        a.setInterpolator(new DecelerateInterpolator(2f));
        a.addUpdateListener(x -> {
            grow = (float) x.getAnimatedValue();
            invalidate();
        });
        a.start();
    }

    @Override
    protected void onDraw(Canvas c) {
        int n = values.length;
        if (n == 0) return;
        float d = getResources().getDisplayMetrics().density;
        float w = getWidth();
        float top = valueLabels != null ? 16 * d : 4 * d;
        float base = getHeight() - 20 * d;
        float max = 0;
        for (float v : values) max = Math.max(max, v);
        if (max <= 0) max = 1;
        float slot = w / n, bw = Math.min(22 * d, slot * 0.5f);
        for (int i = 0; i < n; i++) {
            float x = i * slot + (slot - bw) / 2f;
            float delay = Math.max(0, Math.min(1, grow * 1.5f - i / (float) n * 0.5f));
            float bh = values[i] > 0 ? Math.max(3 * d, values[i] / max * (base - top) * delay) : 2 * d;
            r.set(x, base - bh, x + bw, base);
            boolean hi = i == highlight;
            bar.setColor(hi ? c1 : values[i] > 0 ? c2 : (c2 & 0x00FFFFFF) | 0x4D000000);
            c.drawRect(r, bar);
            if (hi) c.drawRect(r, outline);
            text.setColor(0xFF241C15);
            if (valueLabels != null && i < valueLabels.length && valueLabels[i] != null) {
                c.drawText(valueLabels[i], x + bw / 2f, base - bh - 4 * d, text);
            }
            if (i % labelEvery == 0 && i < labels.length) {
                text.setColor(hi ? 0xFF241C15 : 0xFF6A5A48);
                c.drawText(labels[i], x + bw / 2f, getHeight() - 4 * d, text);
            }
        }
        bar.setColor(0xFF241C15);
        c.drawRect(0, base, w, base + Math.max(1f, d), bar);
    }
}
