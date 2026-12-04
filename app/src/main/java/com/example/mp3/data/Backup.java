package com.example.mp3.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import com.example.mp3.model.Song;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Backup / restore of favourites, playlists, history, statistics and settings to a JSON file.
 * Song ids are MediaStore ids, which change after a factory reset or on another phone, so every
 * song is also saved as "title|artist" and remapped to the matching song on restore.
 */
public final class Backup {

    private static final String[] ID_ARRAYS = {"fav", "history"};
    private static final String[] ID_MAPS = {"counts", "listen", "last", "periods"};

    private Backup() {
    }

    public static void write(Context c, Uri dst) throws Exception {
        LibraryStore.get().flush();
        SharedPreferences sp = LibraryStore.get().prefs();
        JSONObject root = new JSONObject();
        root.put("app", "Aurora Music");
        root.put("version", 1);
        root.put("created", System.currentTimeMillis());
        JSONObject prefs = new JSONObject();
        for (Map.Entry<String, ?> e : sp.getAll().entrySet()) {
            Object v = e.getValue();
            JSONObject o = new JSONObject();
            if (v instanceof Boolean) o.put("t", "b");
            else if (v instanceof Integer) o.put("t", "i");
            else if (v instanceof Long) o.put("t", "l");
            else if (v instanceof Float) o.put("t", "f");
            else if (v instanceof String) o.put("t", "s");
            else continue;
            o.put("v", v);
            prefs.put(e.getKey(), o);
        }
        root.put("prefs", prefs);
        JSONObject songs = new JSONObject();
        for (Song s : MusicRepository.get().songs()) songs.put(String.valueOf(s.id), key(s));
        root.put("songs", songs);
        try (OutputStream out = c.getContentResolver().openOutputStream(dst, "wt")) {
            if (out == null) throw new IllegalStateException("no stream");
            out.write(root.toString(1).getBytes(StandardCharsets.UTF_8));
        }
    }

    /** Returns the number of backed-up songs that were found on this device. */
    public static int read(Context c, Uri src) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (InputStream in = c.getContentResolver().openInputStream(src)) {
            if (in == null) throw new IllegalStateException("no stream");
            byte[] b = new byte[16384];
            int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
        }
        JSONObject root = new JSONObject(new String(bo.toByteArray(), StandardCharsets.UTF_8));
        if (!"Aurora Music".equals(root.optString("app"))) throw new IllegalArgumentException("not a backup");

        // old id -> current id
        Map<String, Long> byKey = new HashMap<>();
        for (Song s : MusicRepository.get().songs()) byKey.put(key(s), s.id);
        Map<Long, Long> remap = new HashMap<>();
        JSONObject songs = root.optJSONObject("songs");
        if (songs != null) {
            for (Iterator<String> it = songs.keys(); it.hasNext(); ) {
                String k = it.next();
                Long now = byKey.get(songs.getString(k));
                if (now != null) remap.put(Long.parseLong(k), now);
            }
        }

        JSONObject prefs = root.getJSONObject("prefs");
        SharedPreferences.Editor ed = LibraryStore.get().prefs().edit().clear();
        for (Iterator<String> it = prefs.keys(); it.hasNext(); ) {
            String k = it.next();
            JSONObject o = prefs.getJSONObject(k);
            String t = o.getString("t");
            if ("b".equals(t)) ed.putBoolean(k, o.getBoolean("v"));
            else if ("i".equals(t)) ed.putInt(k, o.getInt("v"));
            else if ("l".equals(t)) ed.putLong(k, o.getLong("v"));
            else if ("f".equals(t)) ed.putFloat(k, (float) o.getDouble("v"));
            else ed.putString(k, remapValue(k, o.getString("v"), remap));
        }
        ed.commit();
        LibraryStore.get().reload();
        return remap.size();
    }

    private static String key(Song s) {
        return MusicRepository.norm(s.title) + "|" + MusicRepository.norm(s.artist);
    }

    private static long map(long id, Map<Long, Long> remap) {
        Long v = remap.get(id);
        return v != null ? v : id;
    }

    private static String remapValue(String k, String v, Map<Long, Long> remap) {
        if (remap.isEmpty()) return v;
        try {
            for (String a : ID_ARRAYS) {
                if (a.equals(k)) return remapArray(new JSONArray(v), remap).toString();
            }
            for (String m : ID_MAPS) {
                if (m.equals(k)) {
                    JSONObject in = new JSONObject(v), out = new JSONObject();
                    for (Iterator<String> it = in.keys(); it.hasNext(); ) {
                        String id = it.next();
                        out.put(String.valueOf(map(Long.parseLong(id), remap)), in.get(id));
                    }
                    return out.toString();
                }
            }
            if ("playlists".equals(k)) {
                JSONArray pls = new JSONArray(v);
                for (int i = 0; i < pls.length(); i++) {
                    JSONObject p = pls.getJSONObject(i);
                    p.put("songs", remapArray(p.getJSONArray("songs"), remap));
                }
                return pls.toString();
            }
        } catch (Exception ignored) {
        }
        return v;
    }

    private static JSONArray remapArray(JSONArray a, Map<Long, Long> remap) throws Exception {
        JSONArray out = new JSONArray();
        for (int i = 0; i < a.length(); i++) out.put(map(a.getLong(i), remap));
        return out;
    }
}
