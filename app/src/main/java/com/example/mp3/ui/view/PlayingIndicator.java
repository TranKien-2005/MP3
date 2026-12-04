package com.example.mp3.ui.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

/** Three dancing bars shown on the currently playing row. */
public class PlayingIndicator extends View {

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private boolean animating;

    public PlayingIndicator(Context c, @Nullable AttributeSet a) {
        super(c, a);
        p.setColor(0xFFFFFFFF);
    }

    public void setColor(int c) {
        p.setColor(c);
        invalidate();
    }

    public void setAnimating(boolean a) {
        animating = a;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float bw = w / 5f;
        float t = SystemClock.uptimeMillis() / 1000f;
        for (int i = 0; i < 3; i++) {
            float v = animating
                    ? (float) (0.3 + 0.7 * Math.abs(Math.sin(t * (3.2 + i * 1.1) + i * 1.7)))
                    : 0.3f + i * 0.15f;
            float bh = h * v;
            float x = bw * (i * 2) * 0.95f + bw * 0.1f;
            r.set(x, h - bh, x + bw, h);
            c.drawRoundRect(r, bw / 2, bw / 2, p);
        }
        if (animating) postInvalidateOnAnimation();
    }
}
