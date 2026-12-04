package com.example.mp3.gl;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Choreographer;
import android.view.TextureView;

import androidx.annotation.NonNull;

/**
 * Transparent OpenGL ES 2 surface (TextureView, so it animates/blends like a normal view)
 * driving a {@link StageRenderer} on its own vsync-paced render thread.
 */
public class Stage3DView extends TextureView implements TextureView.SurfaceTextureListener {

    public final StageRenderer renderer;
    private RenderThread thread;
    private boolean active, hasFrame;
    /** Called on the UI thread when the first frame of a new surface is shown. */
    public Runnable onFirstFrame;

    public Stage3DView(Context c) {
        super(c);
        renderer = new StageRenderer(c);
        setOpaque(false);
        setSurfaceTextureListener(this);
    }

    /** Starts / stops drawing frames (keeps the GL context alive). */
    public void setActive(boolean a) {
        active = a;
        if (thread != null) thread.setRunning(a);
    }

    @Override
    public void onSurfaceTextureAvailable(@NonNull SurfaceTexture st, int w, int h) {
        thread = new RenderThread(st, w, h);
        thread.start();
        thread.setRunning(active);
    }

    @Override
    public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture st, int w, int h) {
        if (thread != null) thread.resize(w, h);
    }

    @Override
    public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture st) {
        if (thread != null) {
            thread.finish();
            thread = null;
        }
        hasFrame = false;
        return true;
    }

    @Override
    public void onSurfaceTextureUpdated(@NonNull SurfaceTexture st) {
        if (!hasFrame) {
            hasFrame = true;
            if (onFirstFrame != null) onFirstFrame.run();
        }
    }

    public boolean hasFrame() {
        return hasFrame;
    }

    private final class RenderThread extends Thread implements Choreographer.FrameCallback {
        private final SurfaceTexture st;
        private int w, h;
        private volatile Handler handler;
        private final Object ready = new Object();
        private boolean running, scheduled, ok;
        private long lastNs;
        private EGLDisplay dpy = EGL14.EGL_NO_DISPLAY;
        private EGLContext ctx = EGL14.EGL_NO_CONTEXT;
        private EGLSurface surf = EGL14.EGL_NO_SURFACE;

        RenderThread(SurfaceTexture st, int w, int h) {
            super("Stage3D");
            this.st = st;
            this.w = w;
            this.h = h;
        }

        @Override
        public void run() {
            Looper.prepare();
            synchronized (ready) {
                handler = new Handler(Looper.myLooper());
                ready.notifyAll();
            }
            ok = initEgl();
            if (ok) {
                renderer.onCreated();
                renderer.onSize(w, h);
            }
            Looper.loop();
            if (ok) renderer.release();
            releaseEgl();
        }

        private Handler handler() {
            synchronized (ready) {
                while (handler == null) {
                    try {
                        ready.wait();
                    } catch (InterruptedException e) {
                        return null;
                    }
                }
                return handler;
            }
        }

        void setRunning(boolean r) {
            Handler hd = handler();
            if (hd == null) return;
            hd.post(() -> {
                running = r && ok;
                if (running && !scheduled) {
                    lastNs = 0;
                    scheduled = true;
                    Choreographer.getInstance().postFrameCallback(this);
                }
            });
        }

        void resize(int nw, int nh) {
            Handler hd = handler();
            if (hd != null) hd.post(() -> {
                w = nw;
                h = nh;
                if (ok) renderer.onSize(nw, nh);
            });
        }

        void finish() {
            Handler hd = handler();
            if (hd == null) return;
            hd.post(() -> {
                running = false;
                Choreographer.getInstance().removeFrameCallback(this);
                Looper l = Looper.myLooper();
                if (l != null) l.quit();
            });
            try {
                join(1500);
            } catch (InterruptedException ignored) {
            }
        }

        @Override
        public void doFrame(long ns) {
            scheduled = false;
            if (!running) return;
            float dt = lastNs == 0 ? 1 / 60f : (ns - lastNs) / 1e9f;
            lastNs = ns;
            try {
                renderer.draw(dt);
            } catch (RuntimeException e) {
                Log.e("Stage3D", "draw", e);
            }
            if (!EGL14.eglSwapBuffers(dpy, surf)) {
                running = false;
                return;
            }
            scheduled = true;
            Choreographer.getInstance().postFrameCallback(this);
        }

        private boolean initEgl() {
            dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            int[] v = new int[2];
            if (!EGL14.eglInitialize(dpy, v, 0, v, 1)) return false;
            EGLConfig cfg = choose(true);
            if (cfg == null) cfg = choose(false);
            if (cfg == null) return false;
            ctx = EGL14.eglCreateContext(dpy, cfg, EGL14.EGL_NO_CONTEXT,
                    new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE}, 0);
            if (ctx == EGL14.EGL_NO_CONTEXT) return false;
            surf = EGL14.eglCreateWindowSurface(dpy, cfg, st, new int[]{EGL14.EGL_NONE}, 0);
            if (surf == null || surf == EGL14.EGL_NO_SURFACE) return false;
            return EGL14.eglMakeCurrent(dpy, surf, surf, ctx);
        }

        private EGLConfig choose(boolean msaa) {
            int[] attrs = msaa ? new int[]{
                    EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_DEPTH_SIZE, 16, EGL14.EGL_RENDERABLE_TYPE, 0x40 /* EGL_OPENGL_ES3_BIT_KHR */,
                    EGL14.EGL_SAMPLE_BUFFERS, 1, EGL14.EGL_SAMPLES, 4, EGL14.EGL_NONE}
                    : new int[]{
                    EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_DEPTH_SIZE, 16, EGL14.EGL_RENDERABLE_TYPE, 0x40 /* EGL_OPENGL_ES3_BIT_KHR */, EGL14.EGL_NONE};
            EGLConfig[] cfg = new EGLConfig[1];
            int[] n = new int[1];
            if (!EGL14.eglChooseConfig(dpy, attrs, 0, cfg, 0, 1, n, 0) || n[0] == 0) return null;
            return cfg[0];
        }

        private void releaseEgl() {
            if (dpy != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                if (surf != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dpy, surf);
                if (ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(dpy, ctx);
                EGL14.eglReleaseThread();
            }
        }
    }
}
