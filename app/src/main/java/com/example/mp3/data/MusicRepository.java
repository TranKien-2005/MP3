package com.example.mp3.data;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;

import androidx.core.content.ContextCompat;

import com.example.mp3.R;
import com.example.mp3.model.Group;
import com.example.mp3.model.Song;

import java.io.File;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Scans the device's MediaStore and exposes songs grouped by album / artist / folder. */
public final class MusicRepository {

    private static MusicRepository sInstance;

    public static MusicRepository get() {
        return sInstance;
    }

    public static void init(Context c) {
        sInstance = new MusicRepository(c.getApplicationContext());
    }

    private final Context ctx;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    private volatile List<Song> songs = new ArrayList<>();
    private final Map<Long, Song> byId = new HashMap<>();
    private List<Group> albums = new ArrayList<>();
    private List<Group> artists = new ArrayList<>();
    private List<Group> folders = new ArrayList<>();
    private boolean loaded, usingDemo;

    private MusicRepository(Context c) {
        ctx = c;
    }

    public void addListener(Runnable r) {
        listeners.add(r);
    }

    public void removeListener(Runnable r) {
        listeners.remove(r);
    }

    public boolean isLoaded() {
        return loaded;
    }

    public boolean isUsingDemo() {
        return usingDemo;
    }

    public static boolean hasPermission(Context c) {
        String p = Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.READ_MEDIA_AUDIO
                : Manifest.permission.READ_EXTERNAL_STORAGE;
        return ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED;
    }

    public void load() {
        io.execute(() -> {
            List<Song> list = new ArrayList<>();
            // Android 10+: the app can always see the songs it imported itself
            if (hasPermission(ctx) || android.os.Build.VERSION.SDK_INT >= 29) list.addAll(query());
            boolean demo = false;
            if (list.isEmpty() || LibraryStore.get().showDemo()) {
                list.addAll(demoSongs());
                demo = true;
            }
            final boolean d = demo;
            sortByTitle(list);
            main.post(() -> publish(list, d));
        });
    }

    private void publish(List<Song> list, boolean demo) {
        songs = Collections.unmodifiableList(list);
        byId.clear();
        for (Song s : list) byId.put(s.id, s);
        albums = group(list, Group.ALBUM);
        artists = group(list, Group.ARTIST);
        folders = group(list, Group.FOLDER);
        usingDemo = demo;
        loaded = true;
        for (Runnable r : listeners) r.run();
    }

    private List<Song> query() {
        List<Song> out = new ArrayList<>();
        Uri uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        String[] proj = {
                MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.DATA, MediaStore.Audio.Media.DATE_ADDED,
                MediaStore.Audio.Media.YEAR, MediaStore.Audio.Media.SIZE
        };
        long minDur = LibraryStore.get().minDurationSec() * 1000L;
        String sel = MediaStore.Audio.Media.IS_MUSIC + "!=0 AND "
                + MediaStore.Audio.Media.DURATION + ">=?";
        try (Cursor c = ctx.getContentResolver().query(uri, proj, sel,
                new String[]{String.valueOf(minDur)}, null)) {
            if (c == null) return out;
            while (c.moveToNext()) {
                long id = c.getLong(0);
                String path = c.getString(6);
                String folder = null;
                if (path != null) {
                    File parent = new File(path).getParentFile();
                    if (parent != null) folder = parent.getName();
                }
                out.add(new Song(id, c.getString(1), c.getString(2), c.getString(3),
                        c.getLong(4), c.getLong(5),
                        ContentUris.withAppendedId(uri, id).toString(), path,
                        c.getLong(7) * 1000L, c.getInt(8), c.getLong(9), folder, null));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private List<Song> demoSongs() {
        String base = "android.resource://" + ctx.getPackageName() + "/";
        long now = System.currentTimeMillis();
        List<Song> l = new ArrayList<>();
        l.add(new Song(-1, "Bình Minh Neon", "Aurora Demo", "Thành Phố Đêm", -1, 30000,
                base + R.raw.demo_neon, null, now, 2026, 0, "Demo", "lyrics/demo_neon.lrc"));
        l.add(new Song(-2, "Mưa Trên Phố", "Lofi Demo", "Chiều Chậm", -2, 30000,
                base + R.raw.demo_rain, null, now - 1000, 2026, 0, "Demo", "lyrics/demo_rain.lrc"));
        l.add(new Song(-3, "Chạy Theo Gió", "Synth Demo", "Thành Phố Đêm", -1, 30000,
                base + R.raw.demo_wind, null, now - 2000, 2026, 0, "Demo", "lyrics/demo_wind.lrc"));
        return l;
    }

    private static void sortByTitle(List<Song> list) {
        Collator col = Collator.getInstance(new Locale("vi"));
        Collections.sort(list, (a, b) -> col.compare(a.title, b.title));
    }

    private static List<Group> group(List<Song> list, int kind) {
        Map<String, Group> map = new LinkedHashMap<>();
        for (Song s : list) {
            String key, title;
            if (kind == Group.ALBUM) {
                key = s.album + "\u0000" + s.albumId;
                title = s.album;
            } else if (kind == Group.ARTIST) {
                key = s.artist;
                title = s.artist;
            } else {
                key = s.folder;
                title = s.folder;
            }
            Group g = map.get(key);
            if (g == null) {
                g = new Group(kind, key, title);
                map.put(key, g);
            }
            g.songs.add(s);
        }
        List<Group> out = new ArrayList<>(map.values());
        Collator col = Collator.getInstance(new Locale("vi"));
        Collections.sort(out, (a, b) -> col.compare(a.title, b.title));
        for (Group g : out) {
            if (kind == Group.ALBUM) {
                g.subtitle = g.songs.get(0).artist;
            } else if (kind == Group.ARTIST) {
                int albums = 0;
                java.util.HashSet<String> set = new java.util.HashSet<>();
                for (Song s : g.songs) if (set.add(s.album)) albums++;
                g.subtitle = albums + " album • " + g.songs.size() + " bài";
            } else {
                g.subtitle = g.songs.size() + " bài hát";
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ getters

    public List<Song> songs() {
        return songs;
    }

    /** A song on the device, or an online song / station the user has played or saved. */
    public Song byId(long id) {
        Song s = byId.get(id);
        return s != null ? s : LibraryStore.get().onlineSong(id);
    }

    public List<Song> byIds(List<Long> ids) {
        List<Song> out = new ArrayList<>();
        for (Long id : ids) {
            Song s = byId(id);
            if (s != null) out.add(s);
        }
        return out;
    }

    public List<Group> albums() {
        return albums;
    }

    public List<Group> artists() {
        return artists;
    }

    public List<Group> folders() {
        return folders;
    }

    public Group find(int kind, String key) {
        List<Group> src = kind == Group.ALBUM ? albums : kind == Group.ARTIST ? artists : folders;
        for (Group g : src) if (g.key.equals(key)) return g;
        return null;
    }

    public Group albumOf(Song s) {
        return find(Group.ALBUM, s.album + "\u0000" + s.albumId);
    }

    public Group artistOf(Song s) {
        return find(Group.ARTIST, s.artist);
    }

    public List<Song> recentlyAdded(int max) {
        List<Song> l = new ArrayList<>(songs);
        Collections.sort(l, (a, b) -> Long.compare(b.dateAdded, a.dateAdded));
        return l.subList(0, Math.min(max, l.size()));
    }

    public List<Song> sorted(int mode) {
        List<Song> l = new ArrayList<>(songs);
        Comparator<Song> c;
        Collator col = Collator.getInstance(new Locale("vi"));
        switch (mode) {
            case 1: c = (a, b) -> col.compare(a.artist, b.artist); break;
            case 2: c = (a, b) -> Long.compare(b.dateAdded, a.dateAdded); break;
            case 3: c = (a, b) -> Long.compare(b.duration, a.duration); break;
            case 4: c = (a, b) -> Integer.compare(LibraryStore.get().playCount(b.id),
                    LibraryStore.get().playCount(a.id)); break;
            default: return l;
        }
        Collections.sort(l, c);
        return l;
    }

    /** Case and accent-insensitive search. */
    public static String norm(String s) {
        if (s == null) return "";
        String n = java.text.Normalizer.normalize(s.toLowerCase(Locale.ROOT),
                java.text.Normalizer.Form.NFD);
        return n.replaceAll("\\p{M}", "").replace('đ', 'd');
    }

    public List<Song> searchSongs(String q) {
        String nq = norm(q.trim());
        List<Song> out = new ArrayList<>();
        if (nq.isEmpty()) return out;
        for (Song s : songs) {
            if (norm(s.title).contains(nq) || norm(s.artist).contains(nq)
                    || norm(s.album).contains(nq)) out.add(s);
        }
        // Titles that start with the query first
        Collections.sort(out, (a, b) -> Boolean.compare(!norm(a.title).startsWith(nq),
                !norm(b.title).startsWith(nq)));
        return out;
    }

    public List<Group> searchGroups(List<Group> src, String q) {
        String nq = norm(q.trim());
        List<Group> out = new ArrayList<>();
        if (nq.isEmpty()) return out;
        for (Group g : src) if (norm(g.title).contains(nq)) out.add(g);
        return out;
    }
}
