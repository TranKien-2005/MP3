package com.example.mp3.ui.view;

import android.content.Context;
import android.graphics.Bitmap;
import android.util.AttributeSet;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.Nullable;

import com.example.mp3.gl.Stage3DView;
import com.example.mp3.gl.StageRenderer;

/**
 * The now-playing "stage": either the 2D artwork (vinyl / card) or one of the
 * real-time 3D scenes modelled in Blender (DJ turntable, dancing Beat Bot).
 */
public class ArtStage extends FrameLayout {

    public static final int VINYL = 0, CARD = 1, TURNTABLE = 2, BOT = 3, COUNT = 4;
    public static final String[] NAMES = {"Mâm đĩa than", "Bìa vuông", "Bàn xoay DJ 3D", "Beat Bot 3D"};

    private final ArtworkView art2d;
    private Stage3DView gl;
    private int style = -1;
    private boolean playing, live = true;
    private Bitmap art;
    private int c1 = 0xFF8B5CF6, c2 = 0xFFEC4899;
    private float progress;
    private StageRenderer.LevelSource levels;

    public ArtStage(Context c, @Nullable AttributeSet a) {
        super(c, a);
        art2d = new ArtworkView(c, null);
        addView(art2d, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    public static boolean is3d(int s) {
        return s == TURNTABLE || s == BOT;
    }

    public void setStyle(int s) {
        if (s < 0 || s >= COUNT) s = VINYL;
        style = s;
        if (is3d(s)) {
            ensureGl();
            gl.renderer.mode = s == TURNTABLE ? StageRenderer.TURNTABLE : StageRenderer.BOT;
            gl.setVisibility(VISIBLE);
            if (gl.hasFrame()) {
                art2d.animate().cancel();
                art2d.setVisibility(GONE);
            } else {
                // the scene takes a moment to load: keep the vinyl as a placeholder until the first frame
                art2d.setStyle(VINYL);
                art2d.setAlpha(1f);
                art2d.setVisibility(VISIBLE);
            }
        } else {
            art2d.animate().cancel();
            art2d.setAlpha(1f);
            art2d.setStyle(s);
            art2d.setVisibility(VISIBLE);
            if (gl != null) gl.setVisibility(GONE);
        }
        updateActive();
    }

    public int getStyle() {
        return style;
    }

    private void ensureGl() {
        if (gl != null) return;
        gl = new Stage3DView(getContext());
        addView(gl, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        StageRenderer r = gl.renderer;
        r.playing = playing;
        r.color1 = c1;
        r.color2 = c2;
        r.progress = progress;
        r.levels = levels;
        if (art != null) r.setArt(art);
        gl.onFirstFrame = () -> {
            if (!is3d(style) || art2d.getVisibility() != VISIBLE) return;
            art2d.animate().alpha(0f).setDuration(350).withEndAction(() -> {
                if (is3d(style)) art2d.setVisibility(GONE);
                art2d.setAlpha(1f);
            }).start();
        };
    }

    public void setPlaying(boolean p) {
        playing = p;
        art2d.setPlaying(p);
        if (gl != null) gl.renderer.playing = p;
    }

    public void setArt(Bitmap b) {
        art = b;
        art2d.setArt(b);
        if (gl != null) gl.renderer.setArt(b);
    }

    public void setGlow(int c) {
        art2d.setGlow(c);
    }

    public void setColors(int a, int b) {
        c1 = a;
        c2 = b;
        if (gl != null) {
            gl.renderer.color1 = a;
            gl.renderer.color2 = b;
        }
    }

    public void setProgress(float p) {
        progress = p;
        art2d.setProgress(p);
        if (gl != null) gl.renderer.progress = p;
    }

    /** The vinyl's tonearm doubles as the seek bar. */
    public void setSeekListener(ArtworkView.SeekListener l) {
        art2d.setSeekListener(l);
    }

    public void setLevelSource(StageRenderer.LevelSource s) {
        levels = s;
        if (gl != null) gl.renderer.levels = s;
    }

    /** Tap reaction: record scratch / bot spin-jump. */
    public boolean poke() {
        if (gl == null || !is3d(style)) return false;
        gl.renderer.poke();
        return true;
    }

    /** Whether the panel is on screen (3D only renders while live). */
    public void setLive(boolean l) {
        live = l;
        updateActive();
    }

    @Override
    protected void onVisibilityChanged(View v, int visibility) {
        super.onVisibilityChanged(v, visibility);
        updateActive();
    }

    private void updateActive() {
        if (gl == null) return;
        gl.setActive(live && is3d(style) && isShown());
    }
}
