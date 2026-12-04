package com.example.mp3.gl;

import android.content.Context;
import android.opengl.GLES20;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** A GPU mesh exported from Blender by tools/blender/build_models.py (.amsh format). */
public final class Mesh {

    public static final int STD = 0, VINYL = 1, LABEL = 2, EMISSIVE = 3, METAL = 4, PLASTIC = 5,
            TINT = 6, FLOOR = 7, TINT2 = 8,
            WOOD = 9, BRUSHED = 10, FELT = 11, GLASS = 12, BRUSHED_RADIAL = 13;

    public String name;
    public final float[] pivot = new float[3];
    public int material;
    public final float[] rgba = new float[4];
    public float rough, metal, clearcoat;
    int vbo, ibo, count;

    private Mesh() {
    }

    /** Loads every object of an asset file and uploads it. Must run on the GL thread. */
    public static Map<String, Mesh> load(Context c, String asset) {
        Map<String, Mesh> out = new LinkedHashMap<>();
        try (InputStream in = c.getAssets().open(asset)) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            ByteBuffer b = ByteBuffer.wrap(bo.toByteArray()).order(ByteOrder.LITTLE_ENDIAN);
            if (b.get() != 'A' || b.get() != 'M' || b.get() != 'S' || b.get() != '2') return out;
            int objects = b.getInt();
            for (int o = 0; o < objects; o++) {
                Mesh m = new Mesh();
                byte[] name = new byte[b.getShort() & 0xFFFF];
                b.get(name);
                m.name = new String(name, StandardCharsets.UTF_8);
                for (int i = 0; i < 3; i++) m.pivot[i] = b.getFloat();
                m.material = b.getInt();
                for (int i = 0; i < 4; i++) m.rgba[i] = b.getFloat();
                m.rough = b.getFloat();
                m.metal = b.getFloat();
                m.clearcoat = b.getFloat();
                int vc = b.getInt(), ic = b.getInt();
                FloatBuffer verts = ByteBuffer.allocateDirect(vc * 28).order(ByteOrder.nativeOrder()).asFloatBuffer();
                FloatBuffer vsrc = b.slice().order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
                vsrc.limit(vc * 7);
                verts.put(vsrc);
                b.position(b.position() + vc * 28);
                verts.position(0);
                ShortBuffer idx = ByteBuffer.allocateDirect(ic * 2).order(ByteOrder.nativeOrder()).asShortBuffer();
                ShortBuffer isrc = b.slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
                isrc.limit(ic);
                idx.put(isrc);
                b.position(b.position() + ic * 2);
                idx.position(0);
                int[] ids = new int[2];
                GLES20.glGenBuffers(2, ids, 0);
                m.vbo = ids[0];
                m.ibo = ids[1];
                GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, m.vbo);
                GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, vc * 28, verts, GLES20.GL_STATIC_DRAW);
                GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, m.ibo);
                GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, ic * 2, idx, GLES20.GL_STATIC_DRAW);
                m.count = ic;
                out.put(m.name, m);
            }
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0);
        } catch (IOException e) {
            Log.e("Mesh", "load " + asset, e);
        }
        return out;
    }

    void draw(int aPos, int aNor, int aAo) {
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo);
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 28, 0);
        GLES20.glVertexAttribPointer(aNor, 3, GLES20.GL_FLOAT, false, 28, 12);
        GLES20.glVertexAttribPointer(aAo, 1, GLES20.GL_FLOAT, false, 28, 24);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo);
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, count, GLES20.GL_UNSIGNED_SHORT, 0);
    }
}
