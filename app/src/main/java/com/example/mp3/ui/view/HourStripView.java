package com.example.mp3.ui.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

import java.util.Calendar;

/**
 * A 24-hour strip printed on paper: one ink bar per hour, the "golden hour"
 * (the most listened hour) in amber, and a dashed marker for the current time.
 */
public class HourStripView extends View {

    private long[] values = new long[24];
    private int peak = -1;
    private int amber = 0xFFF5A524;
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tag = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final float d;

    public HourStripView(Context c, @Nullable AttributeSet a) {
        super(c, a);
        d = getResources().getDisplayMetrics().density;
        line.setColor(0xFF241C15);
        label.setColor(0xFF6A5A48);
        label.setTextSize(11 * d);
        label.setTypeface(com.example.mp3.util.Fonts.label(c, false));
        label.setTextAlign(Paint.Align.CENTER);
        tag.setTextSize(9 * d);
        tag.setTypeface(com.example.mp3.util.Fonts.label(c, true));
        tag.setTextAlign(Paint.Align.CENTER);
        tag.setLetterSpacing(0.1f);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    public void setData(long[] v, int amberColor) {
        values = v == null ? new long[24] : v;
        amber = amberColor;
        peak = -1;
        long max = 0;
        for (int i = 0; i < Math.min(24, values.length); i++) {
            if (values[i] > max) {
                max = values[i];
                peak = i;
            }
        }
        setContentDescription(peak < 0 ? "Chưa có dữ liệu giờ nghe"
                : "Giờ vàng từ " + peak + " giờ đến " + ((peak + 1) % 24) + " giờ");
        invalidate();
    }

    public int peak() {
        return peak;
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        setMeasuredDimension(MeasureSpec.getSize(wSpec), Math.round(80 * d));
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth();
        float base = 58 * d, top = 12 * d;
        float col = w / 24f, bw = Math.min(8 * d, col * 0.6f);
        long max = 1;
        for (long v : values) max = Math.max(max, v);
        for (int i = 0; i < 24 && i < values.length; i++) {
            float x = i * col + (col - bw) / 2f;
            float h = values[i] > 0 ? Math.max(3 * d, values[i] / (float) max * (base - top)) : 2 * d;
            r.set(x, base - h, x + bw, base);
            bar.setColor(i == peak ? amber : values[i] > 0 ? 0xFF241C15 : 0x40241C15);
            c.drawRect(r, bar);
            if (i == peak) {
                line.setStyle(Paint.Style.STROKE);
                line.setStrokeWidth(d);
                c.drawRect(r, line);
                line.setStyle(Paint.Style.FILL);
            }
        }
        line.setStrokeWidth(d);
        c.drawLine(0, base, w, base, line);
        // axis
        for (int t = 0; t <= 24; t += 6) {
            float x = Math.max(8 * d, Math.min(w - 8 * d, t * col));
            c.drawText(String.format(java.util.Locale.US, "%02d", t), x, base + 15 * d, label);
        }
        // now marker
        Calendar cal = Calendar.getInstance();
        float now = cal.get(Calendar.HOUR_OF_DAY) + cal.get(Calendar.MINUTE) / 60f;
        float nx = now * col;
        line.setStrokeWidth(1.4f * d);
        line.setPathEffect(new DashPathEffect(new float[]{3 * d, 3 * d}, 0));
        c.drawLine(nx, top - 2 * d, nx, base, line);
        line.setPathEffect(null);
        String t = "BÂY GIỜ";
        float tw = tag.measureText(t) + 8 * d;
        float tx = Math.max(tw / 2f, Math.min(w - tw / 2f, nx));
        r.set(tx - tw / 2f, 0, tx + tw / 2f, 12 * d);
        bar.setColor(0xFF241C15);
        c.drawRect(r, bar);
        tag.setColor(0xFFEFE6D2);
        c.drawText(t, tx, 9 * d, tag);
    }
}
