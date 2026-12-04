package com.example.mp3.data;

import android.content.Context;
import android.content.SharedPreferences;

import com.example.mp3.model.Playlist;
import com.example.mp3.model.Song;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Persistent user data: favourites, playlists, history, listening statistics and settings.
 * Everything is kept in memory and written to SharedPreferences as JSON.
 */
public final class LibraryStore {

    private static LibraryStore sInstance;

    public static LibraryStore get() {
        return sInstance;
    }

    public static void init(Context c) {
        sInstance = new LibraryStore(c.getApplicationContext());
    }

    private final SharedPreferences sp;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    private final LinkedHashSet<Long> favorites = new LinkedHashSet<>();
    private final List<Playlist> playlists = new ArrayList<>();
    private final List<Long> history = new ArrayList<>();
    private final Map<Long, Integer> playCounts = new HashMap<>();
    private final Map<Long, Long> listenSec = new HashMap<>();
    private final Map<Long, Long> lastPlayed = new HashMap<>();
    private final Map<String, Long> daily = new HashMap<>();
    private final long[] hours = new long[24];
    private final List<String> searches = new ArrayList<>();
    /** Seconds listened per song in each part of the day (see {@link #period(int)}). */
    private final Map<Long, long[]> periods = new HashMap<>();
    /** Online songs and stations the user has played, liked or saved, most recent last. */
    private final LinkedHashMap<Long, Song> online = new LinkedHashMap<>();
    private long totalSec;
    private int pendingWrites;

    private LibraryStore(Context c) {
        sp = c.getSharedPreferences("aurora_library", Context.MODE_PRIVATE);
        read();
    }

    public void addListener(Runnable r) {
        listeners.add(r);
    }

    public void removeListener(Runnable r) {
        listeners.remove(r);
    }

    private void changed() {
        for (Runnable r : listeners) r.run();
    }

    // ------------------------------------------------------------------ persistence

    private void read() {
        try {
            for (long id : longs(sp.getString("fav", "[]"))) favorites.add(id);
            history.addAll(longs(sp.getString("history", "[]")));
            JSONArray pls = new JSONArray(sp.getString("playlists", "[]"));
            for (int i = 0; i < pls.length(); i++) {
                JSONObject o = pls.getJSONObject(i);
                Playlist p = new Playlist(o.getLong("id"), o.getString("name"), o.optLong("created"));
                p.songIds.addAll(longs(o.getJSONArray("songs").toString()));
                playlists.add(p);
            }
            JSONObject pc = new JSONObject(sp.getString("counts", "{}"));
            for (java.util.Iterator<String> it = pc.keys(); it.hasNext(); ) {
                String k = it.next();
                playCounts.put(Long.parseLong(k), pc.getInt(k));
            }
            JSONObject ls = new JSONObject(sp.getString("listen", "{}"));
            for (java.util.Iterator<String> it = ls.keys(); it.hasNext(); ) {
                String k = it.next();
                listenSec.put(Long.parseLong(k), ls.getLong(k));
            }
            JSONObject lp = new JSONObject(sp.getString("last", "{}"));
            for (java.util.Iterator<String> it = lp.keys(); it.hasNext(); ) {
                String k = it.next();
                lastPlayed.put(Long.parseLong(k), lp.getLong(k));
            }
            JSONObject d = new JSONObject(sp.getString("daily", "{}"));
            for (java.util.Iterator<String> it = d.keys(); it.hasNext(); ) {
                String k = it.next();
                daily.put(k, d.getLong(k));
            }
            JSONArray h = new JSONArray(sp.getString("hours", "[]"));
            for (int i = 0; i < Math.min(24, h.length()); i++) hours[i] = h.getLong(i);
            JSONArray s = new JSONArray(sp.getString("searches", "[]"));
            for (int i = 0; i < s.length(); i++) searches.add(s.getString(i));
            totalSec = sp.getLong("total", 0);
            JSONObject per = new JSONObject(sp.getString("periods", "{}"));
            for (java.util.Iterator<String> it = per.keys(); it.hasNext(); ) {
                String k = it.next();
                JSONArray a = per.getJSONArray(k);
                long[] v = new long[PERIODS];
                for (int i = 0; i < Math.min(PERIODS, a.length()); i++) v[i] = a.getLong(i);
                periods.put(Long.parseLong(k), v);
            }
            JSONArray on = new JSONArray(sp.getString("online", "[]"));
            for (int i = 0; i < on.length(); i++) {
                Song song = Song.fromJson(on.getJSONObject(i));
                if (song != null) online.put(song.id, song);
            }
        } catch (Exception ignored) {
        }
    }

    private static List<Long> longs(String json) {
        List<Long> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(json);
            for (int i = 0; i < a.length(); i++) out.add(a.getLong(i));
        } catch (Exception ignored) {
        }
        return out;
    }

    private static <K, V> JSONObject map(Map<K, V> m) {
        JSONObject o = new JSONObject();
        try {
            for (Map.Entry<K, V> e : m.entrySet()) o.put(String.valueOf(e.getKey()), e.getValue());
        } catch (Exception ignored) {
        }
        return o;
    }

    private void writeLibrary() {
        try {
            JSONArray pls = new JSONArray();
            for (Playlist p : playlists) {
                JSONObject o = new JSONObject();
                o.put("id", p.id);
                o.put("name", p.name);
                o.put("created", p.created);
                o.put("songs", new JSONArray(p.songIds));
                pls.put(o);
            }
            JSONArray on = new JSONArray();
            for (Song song : online.values()) on.put(song.toJson());
            sp.edit()
                    .putString("online", on.toString())
                    .putString("fav", new JSONArray(favorites).toString())
                    .putString("playlists", pls.toString())
                    .putString("history", new JSONArray(history).toString())
                    .putString("searches", new JSONArray(searches).toString())
                    .apply();
        } catch (Exception ignored) {
        }
    }

    private void writeStats() {
        JSONArray h = new JSONArray();
        for (long v : hours) h.put(v);
        JSONObject per = new JSONObject();
        try {
            for (Map.Entry<Long, long[]> e : periods.entrySet()) {
                JSONArray a = new JSONArray();
                for (long v : e.getValue()) a.put(v);
                per.put(String.valueOf(e.getKey()), a);
            }
        } catch (Exception ignored) {
        }
        sp.edit()
                .putString("periods", per.toString())
                .putString("counts", map(playCounts).toString())
                .putString("listen", map(listenSec).toString())
                .putString("last", map(lastPlayed).toString())
                .putString("daily", map(daily).toString())
                .putString("hours", h.toString())
                .putLong("total", totalSec)
                .apply();
    }

    /** Re-reads everything from preferences (after a restore) and notifies listeners. */
    public void reload() {
        favorites.clear();
        playlists.clear();
        history.clear();
        playCounts.clear();
        listenSec.clear();
        lastPlayed.clear();
        daily.clear();
        java.util.Arrays.fill(hours, 0);
        searches.clear();
        periods.clear();
        online.clear();
        totalSec = 0;
        read();
        changed();
    }

    public void flush() {
        writeStats();
        writeLibrary();
    }

    // ------------------------------------------------------------------ favourites

    public boolean isFavorite(long id) {
        return favorites.contains(id);
    }

    public boolean toggleFavorite(long id) {
        boolean now;
        if (favorites.remove(id)) now = false;
        else {
            favorites.add(id);
            now = true;
        }
        writeLibrary();
        changed();
        return now;
    }

    /** Likes or unlikes a song; online songs are remembered so the like list can show them. */
    public boolean toggleFavorite(Song s) {
        if (s.isOnline() && !favorites.contains(s.id)) rememberOnline(s);
        return toggleFavorite(s.id);
    }

    public List<Long> favorites() {
        List<Long> l = new ArrayList<>(favorites);
        Collections.reverse(l);
        return l;
    }

    // ------------------------------------------------------------------ playlists

    public List<Playlist> playlists() {
        return playlists;
    }

    public Playlist playlist(long id) {
        for (Playlist p : playlists) if (p.id == id) return p;
        return null;
    }

    public Playlist createPlaylist(String name) {
        Playlist p = new Playlist(System.currentTimeMillis(), name, System.currentTimeMillis());
        playlists.add(0, p);
        writeLibrary();
        changed();
        return p;
    }

    public void renamePlaylist(Playlist p, String name) {
        p.name = name;
        writeLibrary();
        changed();
    }

    public void deletePlaylist(Playlist p) {
        playlists.remove(p);
        writeLibrary();
        changed();
    }

    /** @return false if it was already there. */
    public boolean addToPlaylist(Playlist p, long songId) {
        if (p.songIds.contains(songId)) return false;
        p.songIds.add(songId);
        writeLibrary();
        changed();
        return true;
    }

    public void addAllToPlaylist(Playlist p, List<Long> ids) {
        for (Long id : ids) if (!p.songIds.contains(id)) p.songIds.add(id);
        writeLibrary();
        changed();
    }

    public void removeFromPlaylist(Playlist p, long songId) {
        p.songIds.remove(songId);
        writeLibrary();
        changed();
    }

    public void movePlaylistItem(Playlist p, int from, int to) {
        Long id = p.songIds.remove(from);
        p.songIds.add(to, id);
        writeLibrary();
    }

    // ------------------------------------------------------------------ history & stats

    public void onSongStarted(long id) {
        history.remove(id);
        history.add(0, id);
        while (history.size() > 100) history.remove(history.size() - 1);
        lastPlayed.put(id, System.currentTimeMillis());
        writeLibrary();
        changed();
    }

    public void countPlay(long id) {
        Integer c = playCounts.get(id);
        playCounts.put(id, c == null ? 1 : c + 1);
        writeStats();
    }

    /** Called once per second of real listening. */
    public void tickListen(long id) {
        totalSec++;
        Long v = listenSec.get(id);
        listenSec.put(id, v == null ? 1 : v + 1);
        Calendar c = Calendar.getInstance();
        hours[c.get(Calendar.HOUR_OF_DAY)]++;
        long[] per = periods.get(id);
        if (per == null) {
            per = new long[PERIODS];
            periods.put(id, per);
        }
        per[period(c.get(Calendar.HOUR_OF_DAY))]++;
        String day = dayKey(c.getTime());
        Long d = daily.get(day);
        daily.put(day, d == null ? 1 : d + 1);
        if (++pendingWrites >= 15) {
            pendingWrites = 0;
            writeStats();
        }
    }

    public static String dayKey(Date d) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(d);
    }

    public List<Long> history() {
        return history;
    }

    public int playCount(long id) {
        Integer c = playCounts.get(id);
        return c == null ? 0 : c;
    }

    public long listenSeconds(long id) {
        Long v = listenSec.get(id);
        return v == null ? 0 : v;
    }

    public long lastPlayed(long id) {
        Long v = lastPlayed.get(id);
        return v == null ? 0 : v;
    }

    public long totalSeconds() {
        return totalSec;
    }

    public long[] hours() {
        return hours;
    }

    public long daySeconds(String key) {
        Long v = daily.get(key);
        return v == null ? 0 : v;
    }

    public int totalPlays() {
        int t = 0;
        for (int v : playCounts.values()) t += v;
        return t;
    }

    public Map<Long, Integer> playCounts() {
        return playCounts;
    }

    /** Consecutive days (ending today or yesterday) with any listening. */
    public int streak() {
        Calendar c = Calendar.getInstance();
        if (daySeconds(dayKey(c.getTime())) == 0) c.add(Calendar.DAY_OF_YEAR, -1);
        int n = 0;
        while (daySeconds(dayKey(c.getTime())) > 0) {
            n++;
            c.add(Calendar.DAY_OF_YEAR, -1);
        }
        return n;
    }

    public void clearStats() {
        playCounts.clear();
        listenSec.clear();
        lastPlayed.clear();
        daily.clear();
        java.util.Arrays.fill(hours, 0);
        periods.clear();
        totalSec = 0;
        history.clear();
        flush();
        changed();
    }

    // ------------------------------------------------------------------ parts of the day

    /** Khuya 0–5, sáng sớm 5–9, sáng 9–12, trưa 12–14, chiều 14–18, tối 18–22, đêm 22–24 (= khuya). */
    public static final int PERIODS = 6;
    public static final int[] PERIOD_START = {22, 5, 9, 12, 14, 18};
    public static final int[] PERIOD_END = {5, 9, 12, 14, 18, 22};

    public static int period(int hour) {
        if (hour >= 22 || hour < 5) return 0;
        if (hour < 9) return 1;
        if (hour < 12) return 2;
        if (hour < 14) return 3;
        if (hour < 18) return 4;
        return 5;
    }

    /** Seconds this song was listened to during the given part of the day. */
    public long periodSeconds(long id, int period) {
        long[] v = periods.get(id);
        return v == null ? 0 : v[period];
    }

    // ------------------------------------------------------------------ online songs

    /** Keeps an online song's details so likes, playlists and history can show it later. */
    public void rememberOnline(Song s) {
        if (s == null || !s.isOnline()) return;
        online.remove(s.id);
        online.put(s.id, s);
        if (online.size() > 300) {
            java.util.Iterator<Map.Entry<Long, Song>> it = online.entrySet().iterator();
            while (online.size() > 300 && it.hasNext()) {
                long id = it.next().getKey();
                if (!favorites.contains(id) && !inAnyPlaylist(id)) it.remove();
            }
        }
        writeLibrary();
    }

    public Song onlineSong(long id) {
        return online.get(id);
    }

    /** Online songs and stations the user liked, newest first. */
    public List<Song> likedOnline(boolean stations) {
        List<Song> out = new ArrayList<>();
        for (Long id : favorites()) {
            Song s = online.get(id);
            if (s != null && s.live == stations) out.add(s);
        }
        return out;
    }

    private boolean inAnyPlaylist(long id) {
        for (Playlist p : playlists) if (p.songIds.contains(id)) return true;
        return false;
    }

    // ------------------------------------------------------------------ searches

    public List<String> recentSearches() {
        return searches;
    }

    public void addSearch(String q) {
        q = q.trim();
        if (q.isEmpty()) return;
        searches.remove(q);
        searches.add(0, q);
        while (searches.size() > 8) searches.remove(searches.size() - 1);
        writeLibrary();
    }

    public void clearSearches() {
        searches.clear();
        writeLibrary();
    }

    // ------------------------------------------------------------------ settings

    public int accent() {
        return sp.getInt("accent", 0);
    }

    public void setAccent(int i) {
        sp.edit().putInt("accent", i).apply();
    }

    /** 0 = vinyl, 1 = card. */
    public int artStyle() {
        return sp.getInt("artStyle", 0);
    }

    public void setArtStyle(int s) {
        sp.edit().putInt("artStyle", s).apply();
    }

    public boolean bool(String key, boolean def) {
        return sp.getBoolean(key, def);
    }

    public void setBool(String key, boolean v) {
        sp.edit().putBoolean(key, v).apply();
    }

    public boolean shakeToSkip() {
        return bool("shake", false);
    }

    public boolean fade() {
        return bool("fade", true);
    }

    public boolean keepScreenOn() {
        return bool("screenOn", false);
    }

    public boolean showDemo() {
        return bool("demo", false);
    }

    public boolean realVisualizer() {
        return bool("realViz", false);
    }

    public int minDurationSec() {
        return sp.getInt("minDur", 20);
    }

    public void setMinDurationSec(int s) {
        sp.edit().putInt("minDur", s).apply();
    }

    /** Keep playing similar music when the queue runs out (like "Autoplay"). */
    public boolean autoplay() {
        return bool("autoplay", true);
    }

    /** Look up synced lyrics on LRCLIB when a song has none. */
    public boolean autoLyrics() {
        return bool("autoLyrics", true);
    }

    public int crossfadeMs() {
        return sp.getInt("xfade", 0);
    }

    public SharedPreferences prefs() {
        return sp;
    }
}
