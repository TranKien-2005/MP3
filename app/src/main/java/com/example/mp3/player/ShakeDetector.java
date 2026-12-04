package com.example.mp3.player;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

/** Detects a firm shake of the phone to skip to the next song. */
public final class ShakeDetector implements SensorEventListener {

    private final SensorManager sm;
    private final Runnable onShake;
    private long last;
    private int hits;
    private long firstHit;

    public ShakeDetector(Context c, Runnable onShake) {
        sm = (SensorManager) c.getSystemService(Context.SENSOR_SERVICE);
        this.onShake = onShake;
    }

    public void start() {
        if (sm == null) return;
        Sensor a = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (a != null) sm.registerListener(this, a, SensorManager.SENSOR_DELAY_UI);
    }

    public void stop() {
        if (sm != null) sm.unregisterListener(this);
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        float gx = e.values[0] / SensorManager.GRAVITY_EARTH;
        float gy = e.values[1] / SensorManager.GRAVITY_EARTH;
        float gz = e.values[2] / SensorManager.GRAVITY_EARTH;
        double g = Math.sqrt(gx * gx + gy * gy + gz * gz);
        long now = System.currentTimeMillis();
        if (g > 2.6) {
            if (now - firstHit > 700) {
                firstHit = now;
                hits = 0;
            }
            hits++;
            if (hits >= 2 && now - last > 1500) {
                last = now;
                hits = 0;
                onShake.run();
            }
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }
}
