package com.example.mp3.ui.view;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;

import androidx.annotation.Nullable;

/**
 * Now-playing artwork. Two styles:
 * vinyl – a spinning record with grooves, sheen and a tonearm that swings in while playing;
 * card – a rounded cover that "breathes" larger while playing (like modern players).
 * Cross-fades between covers on song change.
 */
public class ArtworkView extends View {

    public static final int VINYL = 0, CARD = 1;

    private int style = VINYL;
    private Bitmap art, oldArt;
    private float crossfade = 1f;
    private float rotation;
    private float armAngle; // 0 = resting, 1 = on record
    private boolean playing;
    private int glow = 0xFF8B5CF6;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint groove = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix m = new Matrix();
    private final RectF rect = new RectF();
    private ValueAnimator spin, arm, fade;
    private final java.util.Map<Bitmap, BitmapShader> shaders = new java.util.HashMap<>();
    private final Paint armPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.Path armPath = new android.graphics.Path();
    private Shader glowShader, sheenShader;
    private float shaderKey = -1;
    private int shaderGlow;
    private float progress;
    private boolean dragging;
    private float dragProgress;
    private SeekListener seekListener;
    private final Paint armOutline = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** Receives tonearm drags: the arm is the seek bar of the "Phòng nghe xưa" player. */
    public interface SeekListener {
        void onScrub(float fraction);

        void onSeek(float fraction);
    }

    public ArtworkView(Context c, @Nullable AttributeSet a) {
        super(c, a);
        groove.setStyle(Paint.Style.STROKE);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                float[] g = geometry();
                if (style == VINYL) {
                    o.setOval((int) (g[0] - g[2]), (int) (g[1] - g[2]), (int) (g[0] + g[2]), (int) (g[1] + g[2]));
                } else {
                    o.setRoundRect((int) (g[0] - g[2]), (int) (g[1] - g[2]), (int) (g[0] + g[2]),
                            (int) (g[1] + g[2]), g[2] * 0.08f);
                }
            }
        });
        spin = ValueAnimator.ofFloat(0f, 360f);
        spin.setDuration(14000);
        spin.setRepeatCount(ValueAnimator.INFINITE);
        spin.setInterpolator(new LinearInterpolator());
        spin.addUpdateListener(v -> {
            rotation = (float) v.getAnimatedValue();
            if (style == VINYL) invalidate();
        });
    }

    /** {cx, cy, radius} of the main disc/cover. */
    private float[] geometry() {
        float w = getWidth(), h = getHeight();
        float size = Math.min(w, h);
        float r = style == VINYL ? Math.min(w * 0.36f, h * 0.45f) : size * 0.46f;
        float cx = style == VINYL ? w * 0.42f : w / 2f;
        return new float[]{cx, h / 2f, r};
    }

    public void setStyle(int s) {
        style = s;
        invalidateOutline();
        setScaleX(1f);
        setScaleY(1f);
        applyPlayingScale(false);
        invalidate();
    }

    public int getStyle() {
        return style;
    }

    public void setProgress(float p) {
        progress = Math.max(0f, Math.min(1f, p));
        if (style == VINYL && !dragging) invalidate();
    }

    public void setSeekListener(SeekListener l) {
        seekListener = l;
    }

    public void setGlow(int c) {
        glow = c;
        invalidate();
    }

    public void setArt(Bitmap b) {
        if (b == art) return;
        oldArt = art;
        art = b;
        if (fade != null) fade.cancel();
        if (oldArt == null) {
            crossfade = 1f;
            invalidate();
            return;
        }
        crossfade = 0f;
        fade = ValueAnimator.ofFloat(0f, 1f);
        fade.setDuration(450);
        fade.addUpdateListener(v -> {
            crossfade = (float) v.getAnimatedValue();
            invalidate();
        });
        fade.start();
    }

    public void setPlaying(boolean pl) {
        if (playing == pl && (spin.isStarted() || !pl)) {
            return;
        }
        playing = pl;
        if (pl) {
            if (spin.isPaused()) spin.resume();
            else if (!spin.isStarted()) spin.start();
        } else if (spin.isStarted()) spin.pause();
        if (arm != null) arm.cancel();
        arm = ValueAnimator.ofFloat(armAngle, pl ? 1f : 0f);
        arm.setDuration(600);
        arm.setInterpolator(new OvershootInterpolator(1.2f));
        arm.addUpdateListener(v -> {
            armAngle = (float) v.getAnimatedValue();
            invalidate();
        });
        arm.start();
        applyPlayingScale(true);
    }

    private void applyPlayingScale(boolean animate) {
        float target = style == CARD ? (playing ? 1f : 0.84f) : 1f;
        if (animate) {
            animate().scaleX(target).scaleY(target).setDuration(550)
                    .setInterpolator(new OvershootInterpolator(1.4f)).start();
        } else {
            setScaleX(target);
            setScaleY(target);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        spin.pause();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (playing && spin.isPaused()) spin.resume();
    }

    @Override
    protected void onDraw(Canvas c) {
        float[] g = geometry();
        float cx = g[0], cy = g[1], r = g[2];
        if (style == VINYL) drawVinyl(c, cx, cy, r);
        else drawCard(c, cx, cy, r);
    }

    private void drawCover(Canvas c, Bitmap b, float cx, float cy, float half, boolean circle, float alpha) {
        if (b == null || alpha <= 0f) return;
        BitmapShader sh = shaders.get(b);
        if (sh == null) {
            if (shaders.size() > 3) shaders.clear();
            sh = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            shaders.put(b, sh);
        }
        float scale = (half * 2f) / Math.min(b.getWidth(), b.getHeight());
        m.reset();
        m.setScale(scale, scale);
        m.postTranslate(cx - b.getWidth() * scale / 2f, cy - b.getHeight() * scale / 2f);
        sh.setLocalMatrix(m);
        p.setShader(sh);
        p.setAlpha((int) (alpha * 255));
        if (circle) c.drawCircle(cx, cy, half, p);
        else {
            rect.set(cx - half, cy - half, cx + half, cy + half);
            c.drawRoundRect(rect, half * 0.08f, half * 0.08f, p);
        }
        p.setShader(null);
        p.setAlpha(255);
    }

    private void drawCard(Canvas c, float cx, float cy, float r) {
        // glow
        p.setShader(new RadialGradient(cx, cy + r * 0.15f, r * 1.25f,
                new int[]{withAlpha(glow, 0.45f), withAlpha(glow, 0f)}, null, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy + r * 0.15f, r * 1.25f, p);
        p.setShader(null);
        drawCover(c, oldArt, cx, cy, r, false, 1f - crossfade);
        drawCover(c, art, cx, cy, r, false, crossfade);
    }

    private void drawVinyl(Canvas c, float cx, float cy, float r) {
        ensureShaders(cx, cy, r);
        float d = getResources().getDisplayMetrics().density;
        // platter: dark rubber mat with a brass rim and a soft shadow
        p.setColor(0x59000000);
        c.drawCircle(cx, cy + 6 * d, r * 1.05f, p);
        p.setColor(0xFF2A211B);
        c.drawCircle(cx, cy, r * 1.05f, p);
        groove.setColor(0xFFC9A45C);
        groove.setStrokeWidth(3 * d);
        c.drawCircle(cx, cy, r * 1.05f - 1.5f * d, groove);

        c.save();
        c.rotate(rotation, cx, cy);
        // record body
        p.setColor(0xFF161210);
        c.drawCircle(cx, cy, r, p);
        // grooves
        groove.setStrokeWidth(Math.max(1f, r / 220f));
        for (float f = 0.42f; f < 0.98f; f += 0.024f) {
            groove.setColor(Color.argb((int) (14 + 18 * Math.abs(Math.sin(f * 40))), 255, 240, 220));
            c.drawCircle(cx, cy, r * f, groove);
        }
        // label = cover art (printed sleeve or real artwork)
        drawCover(c, oldArt, cx, cy, r * 0.36f, true, 1f - crossfade);
        drawCover(c, art, cx, cy, r * 0.36f, true, crossfade);
        groove.setColor(0x66000000);
        groove.setStrokeWidth(r * 0.012f);
        c.drawCircle(cx, cy, r * 0.36f, groove);
        // spindle
        p.setColor(0xFFD9D0BF);
        c.drawCircle(cx, cy, r * 0.03f, p);
        c.restore();

        // light sheen (does not rotate)
        p.setShader(sheenShader);
        c.drawCircle(cx, cy, r, p);
        p.setShader(null);

        drawTonearm(c, cx, cy, r);
    }

    /** Pivot of the tonearm. */
    private float[] pivot(float cx, float cy, float r) {
        return new float[]{Math.min(getWidth() - r * 0.16f, cx + r * 1.32f), cy - r * 0.86f};
    }

    /** Radius (from the record centre) the stylus sits at for a given progress. */
    private float stylusRadius(float r, float prog) {
        return r * (0.94f - 0.5f * prog);
    }

    /** Stylus position for a target radius from the centre (law of cosines on the arm). */
    private float[] stylusAt(float cx, float cy, float r, float rr) {
        float[] pv = pivot(cx, cy, r);
        float dx = cx - pv[0], dy = cy - pv[1];
        float dist = (float) Math.hypot(dx, dy);
        float len = dist * 0.98f; // arm length reaches just past the label
        float cosPhi = (dist * dist + len * len - rr * rr) / (2 * dist * len);
        cosPhi = Math.max(-1f, Math.min(1f, cosPhi));
        float phi = (float) Math.acos(cosPhi);
        float base = (float) Math.atan2(dy, dx);
        float ang = base - phi; // swing on the outer side of the record
        return new float[]{pv[0] + len * (float) Math.cos(ang), pv[1] + len * (float) Math.sin(ang), ang};
    }

    private void drawTonearm(Canvas c, float cx, float cy, float r) {
        float d = getResources().getDisplayMetrics().density;
        float[] pv = pivot(cx, cy, r);
        float prog = dragging ? dragProgress : progress;
        float onRadius = stylusRadius(r, prog);
        float restRadius = r * 1.22f;
        float rr = restRadius + (onRadius - restRadius) * Math.max(dragging ? 1f : 0f, armAngle);
        float[] s = stylusAt(cx, cy, r, rr);
        float sx = s[0], sy = s[1];
        // counterweight behind the pivot
        float bx = pv[0] - (sx - pv[0]) * 0.18f, by = pv[1] - (sy - pv[1]) * 0.18f;
        armOutline.setStyle(Paint.Style.STROKE);
        armOutline.setStrokeCap(Paint.Cap.ROUND);
        armOutline.setColor(0xFF22140C);
        armOutline.setStrokeWidth(r * 0.075f);
        c.drawLine(pv[0], pv[1], bx, by, armOutline);
        // arm tube: dark outline + cream core
        armOutline.setStrokeWidth(Math.max(5 * d, r * 0.05f));
        c.drawLine(pv[0], pv[1], sx, sy, armOutline);
        armPaint.setStyle(Paint.Style.STROKE);
        armPaint.setStrokeCap(Paint.Cap.ROUND);
        armPaint.setStrokeWidth(Math.max(2.2f * d, r * 0.022f));
        armPaint.setColor(0xFFE3CF9C);
        c.drawLine(pv[0], pv[1], sx, sy, armPaint);
        // head shell
        c.save();
        c.rotate((float) Math.toDegrees(s[2]) + 90f, sx, sy);
        p.setColor(0xFF22140C);
        rect.set(sx - r * 0.07f, sy - r * 0.04f, sx + r * 0.07f, sy + r * 0.1f);
        c.drawRoundRect(rect, r * 0.015f, r * 0.015f, p);
        c.restore();
        // brass pivot
        p.setColor(0xFFC9A45C);
        c.drawCircle(pv[0], pv[1], r * 0.13f, p);
        groove.setColor(0xFF22140C);
        groove.setStrokeWidth(1.5f * d);
        c.drawCircle(pv[0], pv[1], r * 0.13f, groove);
        p.setColor(0xFF22140C);
        c.drawCircle(pv[0], pv[1], r * 0.045f, p);
    }

    @Override
    public boolean onTouchEvent(android.view.MotionEvent e) {
        if (style != VINYL || seekListener == null) return super.onTouchEvent(e);
        float[] g = geometry();
        float cx = g[0], cy = g[1], r = g[2];
        switch (e.getActionMasked()) {
            case android.view.MotionEvent.ACTION_DOWN: {
                float[] s = stylusAt(cx, cy, r, stylusRadius(r, progress));
                float[] pv = pivot(cx, cy, r);
                float near = distToSegment(e.getX(), e.getY(), pv[0], pv[1], s[0], s[1]);
                if (armAngle < 0.5f || near > r * 0.18f) return false;
                dragging = true;
                dragProgress = progress;
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            }
            case android.view.MotionEvent.ACTION_MOVE:
                if (!dragging) return false;
                dragProgress = fractionAt(e.getX(), e.getY(), cx, cy, r);
                seekListener.onScrub(dragProgress);
                invalidate();
                return true;
            case android.view.MotionEvent.ACTION_UP:
            case android.view.MotionEvent.ACTION_CANCEL:
                if (!dragging) return false;
                dragging = false;
                progress = dragProgress;
                if (e.getActionMasked() == android.view.MotionEvent.ACTION_UP) seekListener.onSeek(dragProgress);
                invalidate();
                return true;
        }
        return false;
    }

    private float fractionAt(float x, float y, float cx, float cy, float r) {
        float rr = (float) Math.hypot(x - cx, y - cy);
        return Math.max(0f, Math.min(1f, (0.94f - rr / r) / 0.5f));
    }

    private static float distToSegment(float px, float py, float ax, float ay, float bx, float by) {
        float vx = bx - ax, vy = by - ay;
        float t = ((px - ax) * vx + (py - ay) * vy) / Math.max(1e-3f, vx * vx + vy * vy);
        t = Math.max(0f, Math.min(1f, t));
        return (float) Math.hypot(px - (ax + t * vx), py - (ay + t * vy));
    }

    private void ensureShaders(float cx, float cy, float r) {
        float key = cx * 31 + cy * 17 + r;
        if (key == shaderKey && shaderGlow == glow && glowShader != null) return;
        shaderKey = key;
        shaderGlow = glow;
        glowShader = new RadialGradient(cx, cy, r * 1.18f,
                new int[]{withAlpha(glow, 0.35f), withAlpha(glow, 0f)}, new float[]{0.75f, 1f},
                Shader.TileMode.CLAMP);
        sheenShader = new SweepGradient(cx, cy,
                new int[]{0x00FFFFFF, 0x1FFFFFFF, 0x00FFFFFF, 0x00FFFFFF, 0x1AFFFFFF, 0x00FFFFFF, 0x00FFFFFF},
                new float[]{0f, 0.08f, 0.18f, 0.5f, 0.58f, 0.68f, 1f});
    }

    private static int withAlpha(int c, float a) {
        return (c & 0x00FFFFFF) | ((int) (a * 255) << 24);
    }
}
