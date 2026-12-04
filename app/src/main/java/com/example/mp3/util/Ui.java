package com.example.mp3.util;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.TypedArray;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.OvershootInterpolator;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.mp3.R;

import java.util.Locale;

public final class Ui {

    private Ui() {
    }

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    public static String time(long ms) {
        if (ms < 0) ms = 0;
        long s = ms / 1000;
        long h = s / 3600;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, (s % 3600) / 60, s % 60);
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    public static String longDuration(long ms) {
        long min = ms / 60000;
        if (min == 0) return (ms / 1000) + " giây";
        if (min < 60) return min + " phút";
        return (min / 60) + " giờ " + (min % 60) + " phút";
    }

    public static int attr(Context c, int attr) {
        TypedArray a = c.obtainStyledAttributes(new int[]{attr});
        int v = a.getColor(0, 0xFF8B5CF6);
        a.recycle();
        return v;
    }

    public static int accent(Context c) {
        return attr(c, androidx.appcompat.R.attr.colorPrimary);
    }

    public static int accent2(Context c) {
        return attr(c, R.attr.accentSecondary);
    }

    /** Applies the status bar inset as extra top padding (keeps original padding). */
    public static void padTop(View v) {
        final int base = v.getPaddingTop();
        ViewCompat.setOnApplyWindowInsetsListener(v, (view, insets) -> {
            Insets i = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(view.getPaddingLeft(), base + i.top, view.getPaddingRight(), view.getPaddingBottom());
            return insets;
        });
        requestInsetsWhenAttached(v);
    }

    public static void padBottom(View v) {
        final int base = v.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(v, (view, insets) -> {
            Insets i = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(view.getPaddingLeft(), view.getPaddingTop(), view.getPaddingRight(), base + i.bottom);
            return insets;
        });
        requestInsetsWhenAttached(v);
    }

    private static void requestInsetsWhenAttached(View v) {
        if (v.isAttachedToWindow()) {
            ViewCompat.requestApplyInsets(v);
            return;
        }
        v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View view) {
                view.removeOnAttachStateChangeListener(this);
                ViewCompat.requestApplyInsets(view);
            }

            @Override
            public void onViewDetachedFromWindow(View view) {
            }
        });
    }

    /** Springy "press" feedback: shrink on touch, bounce back on release. */
    @SuppressLint("ClickableViewAccessibility")
    public static void pressable(View v) {
        v.setOnTouchListener((view, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    view.animate().scaleX(0.95f).scaleY(0.95f).setDuration(120)
                            .setInterpolator(null).start();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    view.animate().scaleX(1f).scaleY(1f).setDuration(380)
                            .setInterpolator(new OvershootInterpolator(3f)).start();
                    break;
            }
            return false;
        });
    }

    public static void bounce(View v) {
        v.animate().cancel();
        v.setScaleX(0.8f);
        v.setScaleY(0.8f);
        v.animate().scaleX(1f).scaleY(1f).setDuration(420)
                .setInterpolator(new OvershootInterpolator(4f)).start();
    }

    public static void haptic(View v) {
        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    @SuppressWarnings("deprecation")
    public static void vibrate(Context c, long ms) {
        Vibrator vib = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
        if (vib == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 26) vib.vibrate(VibrationEffect.createOneShot(ms, 120));
            else vib.vibrate(ms);
        } catch (Exception ignored) {
        }
    }

    public static String greeting() {
        int h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        if (h < 5) return "Đêm khuya rồi";
        if (h < 11) return "Chào buổi sáng";
        if (h < 14) return "Chào buổi trưa";
        if (h < 18) return "Chào buổi chiều";
        return "Chào buổi tối";
    }
}
