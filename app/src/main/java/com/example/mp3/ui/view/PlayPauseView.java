package com.example.mp3.ui.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import androidx.annotation.Nullable;

/** Circle button whose icon morphs smoothly between ▶ and ❚❚. */
public class PlayPauseView extends View {

    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path left = new Path(), right = new Path();
    private float progress; // 0 = play, 1 = pause
    private ValueAnimator anim;
    private boolean drawCircle = true;

    public PlayPauseView(Context c, @Nullable AttributeSet a) {
        super(c, a);
        bg.setColor(0xFFFFFFFF);
        fg.setColor(0xFF000000);
        setClickable(true);
        setFocusable(true);
        setContentDescription("Phát / Tạm dừng");
    }

    public void setColors(int circle, int icon) {
        bg.setColor(circle);
        fg.setColor(icon);
        invalidate();
    }

    public void setDrawCircle(boolean d) {
        drawCircle = d;
        invalidate();
    }

    public void setPlaying(boolean playing, boolean animate) {
        float target = playing ? 1f : 0f;
        if (anim != null) anim.cancel();
        if (!animate || !isAttachedToWindow()) {
            progress = target;
            invalidate();
            return;
        }
        if (progress == target) return;
        anim = ValueAnimator.ofFloat(progress, target);
        anim.setDuration(280);
        anim.setInterpolator(new DecelerateInterpolator());
        anim.addUpdateListener(v -> {
            progress = (float) v.getAnimatedValue();
            invalidate();
        });
        anim.start();
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float size = Math.min(w, h);
        float cx = w / 2f, cy = h / 2f;
        if (drawCircle) c.drawCircle(cx, cy, size / 2f, bg);
        float s = size * (drawCircle ? 0.36f : 0.40f);
        float t = progress;
        // Pause geometry
        float barW = s * 0.30f, gap = s * 0.22f;
        float pTop = cy - s / 2f, pBot = cy + s / 2f;
        float pl0 = cx - gap / 2f - barW, pl1 = cx - gap / 2f;
        float pr0 = cx + gap / 2f, pr1 = cx + gap / 2f + barW;
        // Play triangle geometry (optically centred)
        float tl = cx - s * 0.40f, tr = cx + s * 0.55f, tm = (tl + tr) / 2f;
        float tTop = cy - s / 2f, tBot = cy + s / 2f;
        float tmTop = lerp(tTop, cy, 0.5f), tmBot = lerp(tBot, cy, 0.5f);

        left.reset();
        left.moveTo(lerp(tl, pl0, t), lerp(tTop, pTop, t));
        left.lineTo(lerp(tm, pl1, t), lerp(tmTop, pTop, t));
        left.lineTo(lerp(tm, pl1, t), lerp(tmBot, pBot, t));
        left.lineTo(lerp(tl, pl0, t), lerp(tBot, pBot, t));
        left.close();

        right.reset();
        float ov = (1f - t) * s * 0.02f; // overlap halves when morphing into a triangle to hide the seam
        right.moveTo(lerp(tm, pr0, t) - ov, lerp(tmTop, pTop, t) - ov);
        right.lineTo(lerp(tr, pr1, t), lerp(cy, pTop, t));
        right.lineTo(lerp(tr, pr1, t), lerp(cy, pBot, t));
        right.lineTo(lerp(tm, pr0, t) - ov, lerp(tmBot, pBot, t) + ov);
        right.close();

        c.save();
        c.rotate(t * 0f, cx, cy);
        left.addPath(right);
        c.drawPath(left, fg);
        c.restore();
    }
}
