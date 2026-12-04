package com.example.mp3.gl;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.opengl.GLES20;
import android.opengl.GLES30;
import android.opengl.GLUtils;
import android.opengl.Matrix;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;
import java.util.Map;
import java.util.Random;

/**
 * Renders the Blender-made 3D scenes: a spinning DJ turntable and the "Beat Bot"
 * dancing on a light-up floor. Everything reacts to the music spectrum.
 * All methods except the volatile setters run on the GL thread.
 */
public final class StageRenderer {

    public static final int TURNTABLE = 0, BOT = 1;

    /** Supplies the current spectrum (0..1 per band); returns false when nothing is available. */
    public interface LevelSource {
        boolean copyLevels(float[] out);
    }

    // ------------------------------------------------------------------ inputs (any thread)
    public volatile int mode = TURNTABLE;
    public volatile boolean playing;
    public volatile float progress;
    public volatile int color1 = 0xFF8B5CF6, color2 = 0xFFEC4899;
    public volatile LevelSource levels;
    private volatile Bitmap pendingArt;
    private volatile int pokeCount;

    private final Context ctx;
    private final Random rnd = new Random();
    private Map<String, Mesh> tt, bot;
    private Program lit, ground, part;
    private int artTex, envTex, woodTex;
    private boolean hasArt;
    private FloatBuffer quad;
    private int width = 1, height = 1;

    private final float[] proj = new float[16], view = new float[16], vp = new float[16];
    private final float[] m = new float[16], tmp = new float[16], nrm = new float[16];
    private final float[] parent = new float[16], head = new float[16], spk = new float[16], root = new float[16];
    private final float[] cam = new float[3];
    private final float[] a1 = new float[3], a2 = new float[3], a1s = new float[3], a2s = new float[3];
    private final float[] col = new float[3];

    // audio analysis
    private static final int BANDS = 42;
    private final float[] bands = new float[BANDS];
    private float bass, mid, treble, level, bassAvg, beatPulse, beatIdx;
    private float period = 0.6f, phase, energy;
    private double lastBeat;
    private float simPhase;
    private final float[] rip = new float[3];
    private int ripNext;

    // animation state
    private double time;
    private float envRot = 0.6f;
    private float recordAngle, spin, armYaw, armLift = 1f, pokeT = 1f, eyeBlink, nextBlink = 2f;
    private int seenPokes;
    private float[] armGeom; // pivot x,z, needle x,z, centre x,z

    // particles
    private static final int MAXP = 420;
    private final float[] px = new float[MAXP], py = new float[MAXP], pz = new float[MAXP];
    private final float[] pvx = new float[MAXP], pvy = new float[MAXP], pvz = new float[MAXP];
    private final float[] plife = new float[MAXP], pmax = new float[MAXP], psize = new float[MAXP];
    private final float[] pr = new float[MAXP], pg = new float[MAXP], pb = new float[MAXP];
    private final int[] pkind = new int[MAXP];
    private int pcount;
    private FloatBuffer pPos, pCol;
    private float spawnAcc;

    public StageRenderer(Context c) {
        ctx = c.getApplicationContext();
    }

    public void setArt(Bitmap b) {
        if (b == null || b.isRecycled()) return;
        Bitmap s = Bitmap.createScaledBitmap(b, 512, 512, true);
        if (s == b) s = b.copy(Bitmap.Config.ARGB_8888, false);
        pendingArt = s;
    }

    public void poke() {
        pokeCount++;
    }

    // ------------------------------------------------------------------ GL lifecycle

    void onCreated() {
        lit = new Program(Shaders.LIT_VS, Shaders.LIT_FS);
        ground = new Program(Shaders.GROUND_VS, Shaders.GROUND_FS);
        part = new Program(Shaders.PART_VS, Shaders.PART_FS);
        tt = Mesh.load(ctx, "models/turntable.amsh");
        bot = Mesh.load(ctx, "models/beatbot.amsh");
        int[] t = new int[1];
        GLES20.glGenTextures(1, t, 0);
        artTex = t[0];
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, artTex);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        Bitmap one = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        one.eraseColor(0xFF444444);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, one, 0);
        one.recycle();
        envTex = loadEnv();
        woodTex = loadTexture("tex/walnut.jpg");
        quad = fb(new float[]{-1, -1, 1, -1, -1, 1, 1, 1});
        pPos = ByteBuffer.allocateDirect(MAXP * 16).order(ByteOrder.nativeOrder()).asFloatBuffer();
        pCol = ByteBuffer.allocateDirect(MAXP * 16).order(ByteOrder.nativeOrder()).asFloatBuffer();
        armGeom = computeArmGeometry();
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthFunc(GLES20.GL_LEQUAL);
    }

    void onSize(int w, int h) {
        width = Math.max(1, w);
        height = Math.max(1, h);
        GLES20.glViewport(0, 0, width, height);
    }

    void release() {
        GLES20.glDeleteTextures(3, new int[]{artTex, envTex, woodTex}, 0);
        for (Map<String, Mesh> map : new Map[]{tt, bot}) {
            if (map == null) continue;
            for (Mesh me : map.values()) GLES20.glDeleteBuffers(2, new int[]{me.vbo, me.ibo}, 0);
        }
    }

    /** Prefiltered HDR environment (CC0 Poly Haven studio) – one roughness level per mip. */
    private int loadEnv() {
        int[] t = new int[1];
        GLES20.glGenTextures(1, t, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0]);
        try (InputStream in = ctx.getAssets().open("env.bin")) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            ByteBuffer b = ByteBuffer.wrap(bo.toByteArray()).order(ByteOrder.LITTLE_ENDIAN);
            b.position(4);
            int levels = b.getInt();
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 2);
            for (int l = 0; l < levels; l++) {
                int w = b.getInt(), h = b.getInt();
                ShortBuffer px = ByteBuffer.allocateDirect(w * h * 6).order(ByteOrder.nativeOrder()).asShortBuffer();
                ShortBuffer src = b.slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
                src.limit(w * h * 3);
                px.put(src);
                b.position(b.position() + w * h * 6);
                px.position(0);
                GLES30.glTexImage2D(GLES20.GL_TEXTURE_2D, l, GLES30.GL_RGB16F, w, h, 0, GLES20.GL_RGB, GLES30.GL_HALF_FLOAT, px);
            }
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAX_LEVEL, levels - 1);
        } catch (Exception e) {
            android.util.Log.e("Stage3D", "env", e);
        }
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        return t[0];
    }

    private int loadTexture(String asset) {
        int[] t = new int[1];
        GLES20.glGenTextures(1, t, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0]);
        try (InputStream in = ctx.getAssets().open(asset)) {
            Bitmap bm = BitmapFactory.decodeStream(in);
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bm, 0);
            bm.recycle();
            GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D);
        } catch (Exception e) {
            android.util.Log.e("Stage3D", asset, e);
        }
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_REPEAT);
        return t[0];
    }

    private static FloatBuffer fb(float[] a) {
        FloatBuffer b = ByteBuffer.allocateDirect(a.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        b.put(a).position(0);
        return b;
    }

    // ------------------------------------------------------------------ frame

    void draw(float dt) {
        dt = Math.min(dt, 0.05f);
        time += dt;
        uploadArt();
        analyse(dt);
        updateColors(dt);
        int pk = pokeCount;
        if (pk != seenPokes) {
            seenPokes = pk;
            pokeT = 0f;
            burst(mode == BOT ? 26 : 18, true);
        }
        if (pokeT < 1f) pokeT = Math.min(1f, pokeT + dt / 0.9f);
        for (int i = 0; i < 3; i++) if (rip[i] > 0) rip[i] = rip[i] + dt * 0.55f > 1.1f ? 0 : rip[i] + dt * 0.55f;

        GLES20.glClearColor(0, 0, 0, 0);
        GLES20.glDepthMask(true);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        if (mode == BOT) drawBotStage(dt);
        else drawTurntable(dt);
        updateParticles(dt);
        drawParticles();
    }

    private void uploadArt() {
        Bitmap b = pendingArt;
        if (b == null) return;
        pendingArt = null;
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, artTex);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0);
        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D);
        b.recycle();
        hasArt = true;
    }

    private void updateColors(float dt) {
        float k = Math.min(1f, dt * 3f);
        int c1 = color1, c2 = color2;
        lerpColor(a1s, c1, k);
        lerpColor(a2s, c2, k);
        for (int i = 0; i < 3; i++) {
            a1[i] = (float) Math.pow(a1s[i], 2.2);
            a2[i] = (float) Math.pow(a2s[i], 2.2);
        }
    }

    private static void lerpColor(float[] out, int c, float k) {
        float r = ((c >> 16) & 255) / 255f, g = ((c >> 8) & 255) / 255f, b = (c & 255) / 255f;
        // keep the accents bright and saturated so the scene never turns muddy
        float mx = Math.max(r, Math.max(g, b));
        if (mx > 0.01f && mx < 0.75f) {
            float s = 0.75f / mx;
            r *= s;
            g *= s;
            b *= s;
        }
        if (out[0] + out[1] + out[2] == 0) k = 1f;
        out[0] += (r - out[0]) * k;
        out[1] += (g - out[1]) * k;
        out[2] += (b - out[2]) * k;
    }

    // ------------------------------------------------------------------ audio

    private void analyse(float dt) {
        LevelSource src = levels;
        boolean ok = src != null && src.copyLevels(bands);
        if (!ok) simulate(dt);
        if (!playing) {
            for (int i = 0; i < BANDS; i++) bands[i] *= 0.9f;
        }
        bass = avg(0, 6);
        mid = avg(6, 20);
        treble = avg(20, BANDS);
        level = avg(0, BANDS);
        bassAvg += (bass - bassAvg) * Math.min(1f, dt * 1.6f);
        double now = time;
        if (playing && bass > bassAvg * 1.12f + 0.03f && now - lastBeat > 0.27) onBeat(now);
        // if the detector stays quiet, keep the groove going on the estimated tempo
        if (playing && now - lastBeat > period * 2.2f) onBeat(now - period * 0.2f);
        beatPulse *= (float) Math.exp(-dt * 5.5);
        float et = playing ? 0.45f + 0.55f * Math.min(1f, level * 1.7f) : 0f;
        energy += (et - energy) * Math.min(1f, dt * 2.5f);
        if (playing) phase += dt / period;
    }

    private void onBeat(double now) {
        double iv = now - lastBeat;
        if (iv > 0.3 && iv < 1.1) period += ((float) iv - period) * 0.25f;
        period = Math.max(0.38f, Math.min(0.95f, period));
        lastBeat = now;
        beatPulse = 1f;
        beatIdx += 1f;
        float err = Math.round(phase) - phase;
        phase += err * 0.35f;
        rip[ripNext] = 0.2f;
        ripNext = (ripNext + 1) % 3;
        burst(mode == BOT ? 10 : 6, false);
    }

    private void simulate(float dt) {
        if (!playing) return;
        simPhase += dt * 3.9f;
        float beat = (float) Math.pow(Math.max(0, Math.sin(simPhase * 1.3)), 6);
        for (int i = 0; i < BANDS; i++) {
            float x = i / (float) BANDS;
            float shape = (float) Math.exp(-x * 1.6) * 0.7f + 0.3f;
            float t = Math.min(1f, shape * (0.35f + 0.35f * rnd.nextFloat() + 0.6f * beat));
            bands[i] += (t - bands[i]) * 0.3f;
        }
    }

    private float avg(int from, int to) {
        float s = 0;
        for (int i = from; i < to; i++) s += bands[i];
        return s / (to - from);
    }

    // ------------------------------------------------------------------ camera & shared uniforms

    private void setupCamera(float tx, float ty, float tz, float yaw, float pitch, float halfW, float halfH, float zoom) {
        float aspect = width / (float) height;
        float fov = 30f;
        float t = (float) Math.tan(Math.toRadians(fov / 2));
        float dist = Math.max(halfH / t, halfW / (t * aspect)) * zoom;
        float cp = (float) Math.cos(pitch);
        cam[0] = tx + dist * (float) Math.sin(yaw) * cp;
        cam[1] = ty + dist * (float) Math.sin(pitch);
        cam[2] = tz + dist * (float) Math.cos(yaw) * cp;
        Matrix.perspectiveM(proj, 0, fov, aspect, 0.1f, 60f);
        Matrix.setLookAtM(view, 0, cam[0], cam[1], cam[2], tx, ty, tz, 0, 1, 0);
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0);
    }

    private void beginLit() {
        lit.use();
        lit.m4("uVP", vp);
        lit.v3("uCam", cam);
        lit.v3("uA1", a1);
        lit.v3("uA2", a2);
        lit.v3("uKeyDir", 0.55f, 1.0f, 0.65f);
        lit.v3("uKeyCol", 1.1f, 1.05f, 1.0f);
        lit.v3("uFillDir", -1.0f, 0.4f, 0.35f);
        lit.v3("uFillCol", a1[0] * 1.6f, a1[1] * 1.6f, a1[2] * 1.6f);
        lit.v3("uRimDir", 0.3f, 0.5f, -1.0f);
        lit.v3("uRimCol", a2[0] * 2.4f, a2[1] * 2.4f, a2[2] * 2.4f);
        lit.f("uEnvRot", envRot);
        lit.f("uExposure", 1.0f);
        lit.f("uEnvGain", 1.0f);
        lit.f("uTime", (float) time);
        lit.f("uDim", 1f);
        lit.f("uRefl", 0f);
        lit.f("uHasTex", hasArt ? 1f : 0f);
        lit.f("uSheen", level * 1.5f);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, artTex);
        GLES20.glUniform1i(lit.u("uTex"), 0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, envTex);
        GLES20.glUniform1i(lit.u("uEnv"), 1);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE2);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, woodTex);
        GLES20.glUniform1i(lit.u("uWood"), 2);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glEnableVertexAttribArray(lit.a("aAo"));
        GLES20.glEnableVertexAttribArray(lit.a("aPos"));
        GLES20.glEnableVertexAttribArray(lit.a("aNor"));
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glDepthMask(true);
    }

    private void endLit() {
        GLES20.glDisableVertexAttribArray(lit.a("aPos"));
        GLES20.glDisableVertexAttribArray(lit.a("aNor"));
        GLES20.glDisableVertexAttribArray(lit.a("aAo"));
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0);
    }

    /** Draws a mesh with model matrix {@code mm}; {@code color} overrides the base colour if non-null. */
    private void draw(Mesh me, float[] mm, float[] color, float emit) {
        if (me == null) return;
        lit.m4("uModel", mm);
        Matrix.invertM(tmp, 0, mm, 0);
        Matrix.transposeM(nrm, 0, tmp, 0);
        lit.m4("uNormal", nrm);
        if (color != null) lit.v3("uColor", color);
        else lit.v3("uColor", me.rgba[0], me.rgba[1], me.rgba[2]);
        lit.f("uMat", me.material);
        lit.f("uRough", me.rough);
        lit.f("uMetal", me.metal);
        lit.f("uCC", me.clearcoat);
        lit.f("uEmit", emit);
        me.draw(lit.a("aPos"), lit.a("aNor"), lit.a("aAo"));
    }

    /** out = base * T(pivot) */
    private static void at(float[] out, float[] base, Mesh me) {
        System.arraycopy(base, 0, out, 0, 16);
        if (me != null) Matrix.translateM(out, 0, me.pivot[0], me.pivot[1], me.pivot[2]);
    }

    /** out = base * T(joint) * R(angles) * T(pivot - joint) – rotates a mesh around an arbitrary joint. */
    private static void joint(float[] out, float[] base, Mesh me, float[] j, float rx, float ry, float rz) {
        System.arraycopy(base, 0, out, 0, 16);
        Matrix.translateM(out, 0, j[0], j[1], j[2]);
        if (ry != 0) Matrix.rotateM(out, 0, ry, 0, 1, 0);
        if (rz != 0) Matrix.rotateM(out, 0, rz, 0, 0, 1);
        if (rx != 0) Matrix.rotateM(out, 0, rx, 1, 0, 0);
        if (me != null) Matrix.translateM(out, 0, me.pivot[0] - j[0], me.pivot[1] - j[1], me.pivot[2] - j[2]);
    }

    private void beginGround() {
        ground.use();
        ground.m4("uVP", vp);
        ground.v3("uA1", a1s);
        ground.v3("uA2", a2s);
        ground.f("uTime", (float) time);
        ground.f("uLevel", level);
        ground.f("uBeat", beatPulse);
        ground.f("uBeatIdx", beatIdx);
        ground.v3("uRip", rip);
        GLES20.glUniform2f(ground.u("uVp"), width, height);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glDepthMask(false);
        int aq = ground.a("aQ");
        GLES20.glEnableVertexAttribArray(aq);
        GLES20.glVertexAttribPointer(aq, 2, GLES20.GL_FLOAT, false, 8, quad);
    }

    private void groundQuad(int modeId, float x, float y, float z, float sx, float sz, float tiles) {
        ground.f("uMode", modeId);
        ground.f("uTiles", tiles);
        ground.v3("uCenter", x, y, z);
        GLES20.glUniform2f(ground.u("uSize"), sx, sz);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }

    private void endGround() {
        GLES20.glDisableVertexAttribArray(ground.a("aQ"));
        GLES20.glDepthMask(true);
        GLES20.glDisable(GLES20.GL_BLEND);
    }

    // ------------------------------------------------------------------ turntable

    private float[] computeArmGeometry() {
        Mesh arm = tt.get("tonearm"), needle = tt.get("needle"), rec = tt.get("record");
        if (arm == null || needle == null || rec == null) return null;
        return new float[]{arm.pivot[0], arm.pivot[2], needle.pivot[0], needle.pivot[2], rec.pivot[0], rec.pivot[2]};
    }

    /** Yaw (degrees) that puts the stylus at radius r from the spindle. */
    private float armYawFor(float r) {
        float[] g = armGeom;
        float ux = g[2] - g[0], uz = g[3] - g[1];
        float wx = g[4] - g[0], wz = g[5] - g[1];
        float d = (float) Math.hypot(ux, uz), dd = (float) Math.hypot(wx, wz);
        float c = (d * d + dd * dd - r * r) / (2 * d * dd);
        float th = (float) Math.acos(Math.max(-1f, Math.min(1f, c)));
        float au = (float) Math.atan2(ux, uz), aw = (float) Math.atan2(wx, wz);
        float c1 = norm(aw + th - au), c2 = norm(aw - th - au);
        return (float) Math.toDegrees(Math.abs(c1) < Math.abs(c2) ? c1 : c2);
    }

    private static float norm(float a) {
        while (a > Math.PI) a -= 2 * Math.PI;
        while (a < -Math.PI) a += 2 * Math.PI;
        return a;
    }

    private void drawTurntable(float dt) {
        float t = (float) time;
        // physics: platter spins up / brakes like a real deck, plus scratch on tap
        float target = playing ? 200f : 0f;
        spin += (target - spin) * Math.min(1f, dt * (playing ? 2.2f : 1.4f));
        float scratch = pokeT < 1f ? (float) (Math.sin(pokeT * Math.PI * 4) * 260 * (1 - pokeT)) : 0f;
        recordAngle -= (spin + scratch) * dt;
        recordAngle %= 360f;

        if (armGeom != null) {
            float r = 0.93f - 0.5f * Math.max(0f, Math.min(1f, progress));
            float want = playing || progress > 0.001f ? armYawFor(r) : 0f;
            float diff = want - armYaw;
            float liftTarget;
            if (Math.abs(diff) > 1.2f) {
                liftTarget = 1f;
                if (armLift > 0.85f) armYaw += Math.max(-50f * dt, Math.min(50f * dt, diff));
            } else {
                armYaw += diff * Math.min(1f, dt * 4f);
                liftTarget = playing ? 0f : 1f;
            }
            armLift += (liftTarget - armLift) * Math.min(1f, dt * 3.5f);
        }

        float yaw = 0.42f + (float) Math.sin(t * 0.17f) * 0.32f;
        float pitch = (float) Math.toRadians(38 + Math.sin(t * 0.11f) * 5);
        float zoom = 1.08f - beatPulse * 0.012f * energy;
        setupCamera(0.0f, 0.12f, 0.08f, yaw, pitch, 1.95f, 1.45f, zoom);

        beginLit();
        Matrix.setIdentityM(root, 0);
        // the whole deck gently "breathes" with the bass
        float thump = 1f + beatPulse * 0.008f * energy;
        Matrix.scaleM(root, 0, thump, thump, thump);
        for (String n : new String[]{"plinth", "plate", "feet", "rest", "controls", "slot", "hinges", "arm_base"}) {
            Mesh me = tt.get(n);
            at(m, root, me);
            draw(me, m, null, 0);
        }
        // spinning parts share the record pivot
        for (String n : new String[]{"platter", "strobe", "mat", "record", "label", "spindle"}) {
            Mesh me = tt.get(n);
            at(m, root, me);
            Matrix.rotateM(m, 0, recordAngle, 0, 1, 0);
            draw(me, m, null, 0);
        }
        Mesh arm = tt.get("tonearm");
        if (arm != null) {
            at(m, root, arm);
            Matrix.rotateM(m, 0, armYaw, 0, 1, 0);
            float wobble = playing ? (float) Math.sin(t * 31) * 0.05f * bass : 0f;
            Matrix.rotateM(m, 0, -armLift * 3.2f - wobble, 1, 0, 0);
            draw(arm, m, null, 0);
        }
        Mesh led = tt.get("led");
        if (led != null) {
            at(m, root, led);
            col[0] = 1f;
            col[1] = 0.18f;
            col[2] = 0.25f;
            draw(led, m, col, playing ? 1.2f + beatPulse * 4f : 0.5f);
        }
        Mesh led2 = tt.get("pitch_led");
        if (led2 != null) {
            at(m, root, led2);
            col[0] = a1s[0];
            col[1] = a1s[1];
            col[2] = a1s[2];
            draw(led2, m, col, playing ? 2.5f : 0.6f);
        }
        endLit();

        beginGround();
        groundQuad(0, 0f, -0.066f, 0f, 2.4f, 2.0f, 0);
        groundQuad(1, -0.0f, -0.067f, 0f, 2.05f, 2.05f, 0);
        endGround();

        // swirl particles rise off the spinning record
        if (playing) {
            spawnAcc += dt * (10f + level * 55f);
            while (spawnAcc > 1f) {
                spawnAcc -= 1f;
                spawnSwirl(false);
            }
        }
    }

    private void spawnSwirl(boolean big) {
        Mesh rec = tt.get("record");
        if (rec == null) return;
        int i = alloc();
        if (i < 0) return;
        pkind[i] = 0;
        float ang = rnd.nextFloat() * 6.2832f, r = 0.4f + rnd.nextFloat() * 0.6f;
        px[i] = ang;
        pz[i] = r;
        py[i] = rec.pivot[1] + 0.03f;
        pvx[i] = rec.pivot[0];
        pvz[i] = rec.pivot[2];
        pvy[i] = 0.25f + rnd.nextFloat() * 0.35f + level * 0.5f;
        pmax[i] = plife[i] = 1.6f + rnd.nextFloat() * 1.2f;
        psize[i] = (big ? 0.12f : 0.05f) + rnd.nextFloat() * 0.06f;
        tint(i);
    }

    // ------------------------------------------------------------------ Beat Bot

    private void drawBotStage(float dt) {
        float t = (float) time;
        float yaw = (float) Math.sin(t * 0.2f) * 0.38f;
        float pitch = (float) Math.toRadians(13 + Math.sin(t * 0.13f) * 4);
        float zoom = 1.0f - beatPulse * 0.025f * energy;
        setupCamera(0f, 1.0f, 0f, yaw, pitch, 2.75f, 1.45f, zoom);

        // blink
        nextBlink -= dt;
        if (nextBlink < 0) {
            eyeBlink = 1f;
            nextBlink = 2.5f + rnd.nextFloat() * 3f;
        }
        eyeBlink = Math.max(0f, eyeBlink - dt * 7f);

        beginLit();
        // mirrored reflection under the glossy floor
        Matrix.setIdentityM(root, 0);
        Matrix.scaleM(root, 0, 1f, -1f, 1f);
        lit.f("uDim", 0.3f);
        lit.f("uRefl", 1f);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        drawBot(root, t);
        GLES20.glDisable(GLES20.GL_BLEND);
        lit.f("uRefl", 0f);
        lit.f("uDim", 1f);
        endLit();

        beginGround();
        groundQuad(2, 0f, 0.002f, 0f, 3.3f, 3.3f, 3.0f);
        endGround();

        beginLit();
        Matrix.setIdentityM(root, 0);
        drawBot(root, t);
        endLit();

        if (playing) {
            spawnAcc += dt * (3f + level * 10f);
            while (spawnAcc > 1f) {
                spawnAcc -= 1f;
                spawnMote();
            }
        }
    }

    private void drawBot(float[] base, float t) {
        float e = energy;
        float idle = 1f - Math.min(1f, e * 2.5f);
        double pph = phase * Math.PI;
        float hop = (float) Math.abs(Math.sin(pph));
        float land = (1f - hop) * (1f - hop);
        float spinT = pokeT < 1f ? pokeT : 1f;
        float spinEase = (float) (1 - Math.pow(1 - spinT, 3));
        float jump = pokeT < 1f ? (float) Math.sin(spinT * Math.PI) * 0.55f : 0f;

        float bounce = hop * 0.2f * e + jump + (float) Math.sin(t * 1.8f) * 0.015f * idle;
        float squash = land * 0.13f * e + beatPulse * 0.04f * e;
        float sway = (float) Math.sin(pph) * 9f * e + (float) Math.sin(t * 0.9f) * 3f * idle;
        float twist = (float) Math.sin(pph * 0.5) * 16f * e + spinEase * 360f;
        float breathe = 1f + (float) Math.sin(t * 2.0f) * 0.015f * idle;

        // head/body group, squashing from the feet
        System.arraycopy(base, 0, head, 0, 16);
        Matrix.translateM(head, 0, 0, bounce, 0);
        Matrix.translateM(head, 0, 0, 0.45f, 0);
        Matrix.rotateM(head, 0, twist, 0, 1, 0);
        Matrix.rotateM(head, 0, sway, 0, 0, 1);
        Matrix.rotateM(head, 0, (float) Math.sin(pph * 2) * 4f * e - 3f * idle, 1, 0, 0);
        Matrix.scaleM(head, 0, 1f + squash * 0.55f, (1f - squash) * breathe, 1f + squash * 0.55f);
        Matrix.translateM(head, 0, 0, -0.45f, 0);

        for (String n : new String[]{"body", "face", "band", "cupL", "cupR", "cupL_pad", "cupR_pad"}) {
            Mesh me = bot.get(n);
            at(m, head, me);
            draw(me, m, null, 0);
        }
        // headphone LEDs cycle between the accents with the beat
        float mixk = 0.5f + 0.5f * (float) Math.sin(t * 2 + beatIdx * 1.3f);
        for (int i = 0; i < 3; i++) col[i] = a1s[i] + (a2s[i] - a1s[i]) * mixk;
        for (String n : new String[]{"cupL_led", "cupR_led"}) {
            Mesh me = bot.get(n);
            at(m, head, me);
            draw(me, m, col, 0.8f + level * 2.5f + beatPulse * 1.5f);
        }
        // eyes: blink, sleepy when paused, pulse with treble
        float eyeY = Math.max(0.08f, (1f - eyeBlink) * (playing ? 1f + treble * 0.25f : 0.35f));
        float eyeX = playing ? 1f + beatPulse * 0.12f : 1f;
        for (String n : new String[]{"eyeL", "eyeR"}) {
            Mesh me = bot.get(n);
            at(m, head, me);
            Matrix.scaleM(m, 0, eyeX, eyeY, 1f);
            draw(me, m, null, 1.6f + level);
        }
        Mesh mouth = bot.get("mouth");
        if (mouth != null) {
            at(m, head, mouth);
            float open = playing ? Math.min(1f, mid * 1.6f) : 0f;
            Matrix.scaleM(m, 0, 1f + open * 0.25f, 1f + open * 1.4f, 1f);
            draw(mouth, m, null, 1.4f);
        }
        col[0] = 1f;
        col[1] = 0.42f;
        col[2] = 0.58f;
        for (String n : new String[]{"cheekL", "cheekR"}) {
            Mesh me = bot.get(n);
            at(m, head, me);
            draw(me, m, col, 0.35f + level * 1.4f + (pokeT < 1f ? 1.5f : 0f));
        }
        // antenna wobbles on a spring
        Mesh stalk = bot.get("antenna"), ball = bot.get("antennaBall");
        if (stalk != null) {
            float wob = -sway * 1.4f + (float) Math.sin(t * 11f) * 14f * beatPulse * e;
            float wobX = (float) Math.cos(t * 7f) * 8f * beatPulse * e;
            joint(m, head, stalk, stalk.pivot, wobX, 0, wob);
            draw(stalk, m, null, 0);
            if (ball != null) {
                joint(m, head, ball, stalk.pivot, wobX, 0, wob);
                col[0] = 1f;
                col[1] = 0.8f;
                col[2] = 0.3f;
                draw(ball, m, col, 1.2f + beatPulse * 5f);
            }
        }
        // arms wave alternately, both up on a strong beat
        float w1 = 0.5f + 0.5f * (float) Math.sin(pph);
        float w2 = 0.5f + 0.5f * (float) Math.sin(pph + Math.PI);
        float cheer = pokeT < 1f ? (float) Math.sin(spinT * Math.PI) : 0f;
        float aL = -(12f + 75f * e * w1 + 120f * cheer) + (float) Math.sin(t * 1.5f) * 4f * idle;
        float aR = (12f + 75f * e * w2 + 120f * cheer) - (float) Math.sin(t * 1.5f) * 4f * idle;
        float fwd = (float) Math.sin(pph) * 18f * e;
        for (int s = 0; s < 2; s++) {
            Mesh armM = bot.get(s == 0 ? "armL" : "armR"), hand = bot.get(s == 0 ? "armL_hand" : "armR_hand");
            if (armM == null) continue;
            float ang = s == 0 ? aL : aR;
            joint(m, head, armM, armM.pivot, s == 0 ? fwd : -fwd, 0, ang);
            draw(armM, m, null, 0);
            joint(m, head, hand, armM.pivot, s == 0 ? fwd : -fwd, 0, ang);
            draw(hand, m, null, 0);
        }
        // feet tap
        for (int s = 0; s < 2; s++) {
            Mesh f = bot.get(s == 0 ? "footL" : "footR");
            if (f == null) continue;
            float w = (float) Math.max(0, Math.sin(pph + (s == 0 ? 0 : Math.PI)));
            float lift = w * 0.12f * e + jump * 0.8f;
            at(m, base, f);
            Matrix.translateM(m, 0, 0, lift, 0);
            Matrix.rotateM(m, 0, twist * 0.3f, 0, 1, 0);
            Matrix.rotateM(m, 0, -w * 25f * e, 1, 0, 0);
            draw(f, m, null, 0);
        }
        // speakers pumping on the sides
        Mesh box = bot.get("speaker"), woof = bot.get("woofer"), tw = bot.get("tweeter");
        for (int s = -1; s <= 1; s += 2) {
            System.arraycopy(base, 0, spk, 0, 16);
            Matrix.translateM(spk, 0, s * 1.95f, 0, 0.15f);
            Matrix.rotateM(spk, 0, -s * 20f, 0, 1, 0);
            Matrix.scaleM(spk, 0, 1f, 1f + beatPulse * 0.035f * e, 1f);
            at(m, spk, box);
            draw(box, m, null, 0);
            Mesh baffle = bot.get("baffle");
            at(m, spk, baffle);
            draw(baffle, m, null, 0);
            float k = playing ? bass * 0.16f + beatPulse * 0.08f : 0f;
            at(m, spk, woof);
            Matrix.scaleM(m, 0, 1f + k, 1f + k, 1f + k * 3f);
            draw(woof, m, null, 0);
            at(m, spk, tw);
            Matrix.scaleM(m, 0, 1f + treble * 0.1f, 1f + treble * 0.1f, 1f + treble * 0.4f);
            draw(tw, m, null, 0);
        }
        // equalizer columns in an arc behind the bot
        Mesh bar = bot.get("bar");
        if (bar != null) {
            int nb = 23;
            float mid0 = (nb - 1) / 2f;
            for (int i = 0; i < nb; i++) {
                double ang = Math.toRadians(-165 + 150.0 * i / (nb - 1));
                float x = (float) Math.cos(ang) * 2.85f, z = (float) Math.sin(ang) * 2.85f - 0.2f;
                int bi = Math.min(BANDS - 1, (int) (Math.abs(i - mid0) / mid0 * 34));
                float v = bands[bi];
                float hgt = 0.12f + v * 2.2f + (bi < 4 ? beatPulse * 0.3f * e : 0f);
                at(m, base, bar);
                Matrix.translateM(m, 0, x, 0, z);
                Matrix.rotateM(m, 0, (float) Math.toDegrees(-ang) + 90f, 0, 1, 0);
                Matrix.scaleM(m, 0, 1.05f, hgt, 1.05f);
                float k = i / (float) (nb - 1);
                for (int c = 0; c < 3; c++) col[c] = a1s[c] + (a2s[c] - a1s[c]) * k;
                draw(bar, m, col, 0.7f + v * 2.2f);
            }
        }
    }

    private void spawnMote() {
        int i = alloc();
        if (i < 0) return;
        pkind[i] = 1;
        float ang = rnd.nextFloat() * 6.2832f, r = 0.8f + rnd.nextFloat() * 2.2f;
        px[i] = (float) Math.sin(ang) * r;
        pz[i] = (float) Math.cos(ang) * r;
        py[i] = 0.05f;
        pvx[i] = (rnd.nextFloat() - 0.5f) * 0.1f;
        pvz[i] = (rnd.nextFloat() - 0.5f) * 0.1f;
        pvy[i] = 0.35f + rnd.nextFloat() * 0.5f;
        pmax[i] = plife[i] = 2.5f + rnd.nextFloat() * 2f;
        psize[i] = 0.04f + rnd.nextFloat() * 0.05f;
        tint(i);
    }

    // ------------------------------------------------------------------ particles

    private int alloc() {
        if (pcount >= MAXP) return -1;
        return pcount++;
    }

    private void tint(int i) {
        float k = rnd.nextFloat();
        float w = rnd.nextFloat() < 0.25f ? 0.7f : 0f;
        pr[i] = (a1s[0] + (a2s[0] - a1s[0]) * k) * (1 - w) + w;
        pg[i] = (a1s[1] + (a2s[1] - a1s[1]) * k) * (1 - w) + w;
        pb[i] = (a1s[2] + (a2s[2] - a1s[2]) * k) * (1 - w) + w;
    }

    private void burst(int n, boolean big) {
        for (int k = 0; k < n; k++) {
            if (mode == TURNTABLE) {
                spawnSwirl(big);
                continue;
            }
            int i = alloc();
            if (i < 0) return;
            pkind[i] = 2;
            float ang = rnd.nextFloat() * 6.2832f;
            float sp = 0.8f + rnd.nextFloat() * (big ? 2.2f : 1.2f);
            px[i] = 0;
            py[i] = 2.3f;
            pz[i] = 0.05f;
            pvx[i] = (float) Math.cos(ang) * sp;
            pvz[i] = (float) Math.sin(ang) * sp * 0.6f;
            pvy[i] = 1.6f + rnd.nextFloat() * (big ? 2.5f : 1.4f);
            pmax[i] = plife[i] = 1.1f + rnd.nextFloat() * 0.8f;
            psize[i] = (big ? 0.1f : 0.07f) + rnd.nextFloat() * 0.05f;
            tint(i);
        }
    }

    private void updateParticles(float dt) {
        float swirlW = 2.0f + spin / 200f * 1.6f + level * 2f;
        for (int i = 0; i < pcount; i++) {
            plife[i] -= dt;
            if (plife[i] <= 0) {
                int l = --pcount;
                px[i] = px[l]; py[i] = py[l]; pz[i] = pz[l];
                pvx[i] = pvx[l]; pvy[i] = pvy[l]; pvz[i] = pvz[l];
                plife[i] = plife[l]; pmax[i] = pmax[l]; psize[i] = psize[l];
                pr[i] = pr[l]; pg[i] = pg[l]; pb[i] = pb[l]; pkind[i] = pkind[l];
                i--;
                continue;
            }
            if (pkind[i] == 0) { // swirl: angle, radius in px/pz
                px[i] -= swirlW * dt;
                pz[i] += dt * 0.22f;
                py[i] += pvy[i] * dt;
            } else {
                if (pkind[i] == 2) pvy[i] -= 3.2f * dt;
                px[i] += pvx[i] * dt;
                py[i] += pvy[i] * dt;
                pz[i] += pvz[i] * dt;
            }
        }
    }

    private void drawParticles() {
        if (pcount == 0) return;
        pPos.position(0);
        pCol.position(0);
        float t = (float) time;
        for (int i = 0; i < pcount; i++) {
            float x = px[i], y = py[i], z = pz[i];
            if (pkind[i] == 0) {
                x = pvx[i] + (float) Math.sin(px[i]) * pz[i];
                z = pvz[i] + (float) Math.cos(px[i]) * pz[i];
            }
            float life = plife[i] / pmax[i];
            float a = (float) Math.sin(life * Math.PI);
            float tw = 0.75f + 0.25f * (float) Math.sin(t * 9 + i * 1.7f);
            pPos.put(x).put(y).put(z).put(psize[i] * (0.6f + 0.4f * life));
            pCol.put(pr[i]).put(pg[i]).put(pb[i]).put(a * tw * 1.4f);
        }
        pPos.position(0);
        pCol.position(0);
        part.use();
        part.m4("uVP", vp);
        part.f("uScale", height / (2f * (float) Math.tan(Math.toRadians(15))));
        int ap = part.a("aP"), ac = part.a("aC");
        GLES20.glEnableVertexAttribArray(ap);
        GLES20.glEnableVertexAttribArray(ac);
        GLES20.glVertexAttribPointer(ap, 4, GLES20.GL_FLOAT, false, 16, pPos);
        GLES20.glVertexAttribPointer(ac, 4, GLES20.GL_FLOAT, false, 16, pCol);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glDepthMask(false);
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, pcount);
        GLES20.glDepthMask(true);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glDisableVertexAttribArray(ap);
        GLES20.glDisableVertexAttribArray(ac);
    }
}
