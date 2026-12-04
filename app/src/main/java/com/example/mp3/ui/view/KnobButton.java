package com.example.mp3.ui.view;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.util.AttributeSet;
import android.widget.ImageView;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatImageButton;

/**
 * A round brass knob (knurled rim + polished cap) that carries a small icon.
 * Used for every round button of the "Phòng nghe xưa" theme.
 */
public class KnobButton extends AppCompatImageButton {

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Shader rim, cap;
    private float key = -1;

    public KnobButton(Context c) {
        this(c, null);
    }

    public KnobButton(Context c, @Nullable AttributeSet a) {
        super(c, a);
        setBackground(null);
        setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        float d = getResources().getDisplayMetrics().density;
        int pad = Math.round(14 * d);
        setPadding(pad, pad, pad, pad);
        setImageTintList(ColorStateList.valueOf(0xFF2B1D14));
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        // keep the icon around 40% of the knob
        int pad = Math.round(Math.min(w, h) * 0.31f);
        setPadding(pad, pad, pad, pad);
    }

    private void ensure(float cx, float cy, float r) {
        float k = cx * 7 + cy * 3 + r;
        if (k == key) return;
        key = k;
        int n = 48;
        int[] cols = new int[n + 1];
        for (int i = 0; i <= n; i++) cols[i] = i % 2 == 0 ? 0xFFA7823F : 0xFFDCBB76;
        rim = new SweepGradient(cx, cy, cols, null);
        cap = new RadialGradient(cx - r * 0.25f, cy - r * 0.3f, r * 1.05f,
                new int[]{0xFFF6E3AE, 0xFFD2B06A, 0xFFA9843F}, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP);
    }

    @Override
    protected void onDraw(Canvas c) {
        float d = getResources().getDisplayMetrics().density;
        float w = getWidth(), h = getHeight();
        float cx = w / 2f, cy = h / 2f;
        float r = Math.min(w, h) / 2f - 3 * d;
        float pressedShift = isPressed() ? 1.5f * d : 0f;
        cy += pressedShift;
        ensure(cx, cy, r);
        p.setShader(null);
        p.setColor(0x66000000);
        c.drawCircle(cx, cy + 2.5f * d - pressedShift, r, p);
        p.setShader(rim);
        c.drawCircle(cx, cy, r, p);
        p.setShader(cap);
        c.drawCircle(cx, cy, r * 0.74f, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, 0.8f * d));
        p.setColor(0x552B1D14);
        c.drawCircle(cx, cy, r * 0.74f, p);
        p.setStyle(Paint.Style.FILL);
        if (pressedShift != 0f) {
            c.save();
            c.translate(0, pressedShift);
            super.onDraw(c);
            c.restore();
        } else {
            super.onDraw(c);
        }
    }

    @Override
    protected void drawableStateChanged() {
        super.drawableStateChanged();
        invalidate();
    }
}
