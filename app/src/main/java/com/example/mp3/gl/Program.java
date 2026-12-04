package com.example.mp3.gl;

import android.opengl.GLES20;
import android.util.Log;

import java.util.HashMap;

/** Small GLSL program wrapper with cached uniform/attribute locations. */
final class Program {

    final int id;
    private final HashMap<String, Integer> loc = new HashMap<>();

    Program(String vs, String fs) {
        int v = compile(GLES20.GL_VERTEX_SHADER, vs);
        int f = compile(GLES20.GL_FRAGMENT_SHADER, fs);
        id = GLES20.glCreateProgram();
        GLES20.glAttachShader(id, v);
        GLES20.glAttachShader(id, f);
        GLES20.glLinkProgram(id);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) Log.e("Program", "link: " + GLES20.glGetProgramInfoLog(id));
        GLES20.glDeleteShader(v);
        GLES20.glDeleteShader(f);
    }

    private static int compile(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) Log.e("Program", "compile: " + GLES20.glGetShaderInfoLog(s));
        return s;
    }

    int u(String name) {
        Integer l = loc.get(name);
        if (l == null) {
            l = GLES20.glGetUniformLocation(id, name);
            loc.put(name, l);
        }
        return l;
    }

    int a(String name) {
        Integer l = loc.get("@" + name);
        if (l == null) {
            l = GLES20.glGetAttribLocation(id, name);
            loc.put("@" + name, l);
        }
        return l;
    }

    void use() {
        GLES20.glUseProgram(id);
    }

    void f(String n, float v) {
        GLES20.glUniform1f(u(n), v);
    }

    void v3(String n, float[] v) {
        GLES20.glUniform3f(u(n), v[0], v[1], v[2]);
    }

    void v3(String n, float x, float y, float z) {
        GLES20.glUniform3f(u(n), x, y, z);
    }

    void m4(String n, float[] m) {
        GLES20.glUniformMatrix4fv(u(n), 1, false, m, 0);
    }
}
