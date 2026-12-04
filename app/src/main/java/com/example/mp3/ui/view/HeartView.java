package com.example.mp3.ui.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.example.mp3.R;

/** Like button with a pop + particle burst when a song is favourited. */
public class HeartView extends View {

    private final Drawable full, outline;
    private boolean liked;
    private float burst = 1f; // 0..1 progress of burst, 1 = finished
    private float scale = 1f;
    private int likeColor = 0xFFEC4899;
    private int idleColor = 0xFFFFFFFF;
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int[] burstColors = {0xFFEC4899, 0xFF8B5CF6, 0xFFFACC15, 0xFF22D3EE, 0xFFF97316};

    public HeartView(Context c, @Nullable AttributeSet a) {
        super(c, a);
        full = ContextCompat.getDrawable(c, R.drawable.ic_heart).mutate();
        outline = ContextCompat.getDrawable(c, R.drawable.ic_heart_outline).mutate();
        setClickable(true);
        setFocusable(true);
        setContentDescription("Yêu thích");
    }

    public void setColors(int like, int idle) {
        likeColor = like;
        idleColor = idle;
        invalidate();
    }

    public boolean isLiked() {
        return liked;
    }

    public void setLiked(boolean l, boolean animate) {
        boolean was = liked;
        liked = l;
        if (animate && l && !was) {
            ValueAnimator s = ValueAnimator.ofFloat(0.3f, 1f);
            s.setDuration(520);
            s.setInterpolator(new OvershootInterpolator(5f));
            s.addUpdateListener(v -> {
                scale = (float) v.getAnimatedValue();
                invalidate();
            });
            s.start();
            ValueAnimator b = ValueAnimator.ofFloat(0f, 1f);
            b.setDuration(650);
            b.setInterpolator(new DecelerateInterpolator());
            b.addUpdateListener(v -> {
                burst = (float) v.getAnimatedValue();
                invalidate();
            });
            b.start();
        } else if (animate) {
            ValueAnimator s = ValueAnimator.ofFloat(0.7f, 1f);
            s.setDuration(260);
            s.addUpdateListener(v -> {
                scale = (float) v.getAnimatedValue();
                invalidate();
            });
            s.start();
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float cx = w / 2f, cy = h / 2f;
        float size = Math.min(w, h) * 0.5f;
        if (burst < 1f) {
            float ringR = size * (0.6f + 1.0f * burst);
            for (int i = 0; i < 10; i++) {
                double ang = Math.PI * 2 * i / 10 + 0.3;
                float dr = size * 0.09f * (1f - burst);
                dot.setColor(burstColors[i % burstColors.length]);
                dot.setAlpha((int) (255 * (1f - burst)));
                c.drawCircle(cx + (float) Math.cos(ang) * ringR, cy + (float) Math.sin(ang) * ringR, dr + 1, dot);
            }
        }
        Drawable d = liked ? full : outline;
        d.setTint(liked ? likeColor : idleColor);
        float half = size / 2f * scale;
        d.setBounds((int) (cx - half), (int) (cy - half), (int) (cx + half), (int) (cy + half));
        d.draw(c);
    }
}
