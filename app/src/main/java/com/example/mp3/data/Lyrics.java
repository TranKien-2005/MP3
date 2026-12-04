package com.example.mp3.data;

import android.content.Context;
import android.net.Uri;

import com.example.mp3.model.Song;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Loads and parses LRC lyrics (synced) or plain text lyrics. */
public final class Lyrics {

    public static final class Line {
        public final long time; // -1 when unsynced
        public final String text;

        Line(long time, String text) {
            this.time = time;
            this.text = text;
        }
    }

    public final List<Line> lines;
    public final boolean synced;
    /** Found on LRCLIB by the app (the saved file carries a marker tag). */
    public boolean fromWeb;

    private static final String WEB_TAG = "[re:Aurora Music · LRCLIB]";

    private Lyrics(List<Line> lines, boolean synced) {
        this.lines = lines;
        this.synced = synced;
    }

    private static final Pattern TAG = Pattern.compile("\\[(\\d{1,2}):(\\d{1,2})(?:[.:](\\d{1,3}))?]");

    public static Lyrics parse(String text) {
        List<Line> out = new ArrayList<>();
        boolean synced = false;
        for (String raw : text.split("\\r?\\n")) {
            Matcher m = TAG.matcher(raw);
            List<Long> times = new ArrayList<>();
            int end = 0;
            while (m.find() && m.start() == end) {
                long min = Long.parseLong(m.group(1));
                long sec = Long.parseLong(m.group(2));
                long frac = 0;
                if (m.group(3) != null) {
                    String f = m.group(3);
                    frac = Long.parseLong(f);
                    if (f.length() == 1) frac *= 100;
                    else if (f.length() == 2) frac *= 10;
                }
                times.add(min * 60000 + sec * 1000 + frac);
                end = m.end();
            }
            String content = raw.substring(end).trim();
            if (!times.isEmpty()) {
                synced = true;
                for (long t : times) out.add(new Line(t, content.isEmpty() ? "♪" : content));
            } else if (!raw.trim().startsWith("[") && !raw.trim().isEmpty()) {
                out.add(new Line(-1, raw.trim()));
            }
        }
        if (synced) {
            List<Line> s = new ArrayList<>();
            for (Line l : out) if (l.time >= 0) s.add(l);
            Collections.sort(s, (a, b) -> Long.compare(a.time, b.time));
            out = s;
        }
        if (out.isEmpty()) return null;
        Lyrics l = new Lyrics(out, synced);
        l.fromWeb = text.startsWith(WEB_TAG);
        return l;
    }

    public int indexAt(long pos) {
        if (!synced) return -1;
        int idx = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).time <= pos + 150) idx = i;
            else break;
        }
        return idx;
    }

    // ------------------------------------------------------------------ loading

    private static File importedFile(Context c, Song s) {
        File dir = new File(c.getFilesDir(), "lyrics");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        return new File(dir, s.id + ".lrc");
    }

    /** Must be called off the main thread. */
    public static Lyrics load(Context c, Song s) {
        try {
            File imp = importedFile(c, s);
            if (imp.exists()) return parse(read(new FileInputStream(imp)));
            if (s.lrcAsset != null) return parse(read(c.getAssets().open(s.lrcAsset)));
            if (s.path != null) {
                int dot = s.path.lastIndexOf('.');
                if (dot > 0) {
                    File f = new File(s.path.substring(0, dot) + ".lrc");
                    if (f.canRead()) return parse(read(new FileInputStream(f)));
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static File missFile(Context c, Song s) {
        return new File(new File(c.getFilesDir(), "lyrics"), s.id + ".miss");
    }

    /** True when the song has no lyrics on the device (so it is worth asking LRCLIB). */
    public static boolean worthFetching(Context c, Song s) {
        if (s.live || s.isDemo()) return false;
        File miss = missFile(c, s);
        // a song LRCLIB did not know is asked again after three days
        return !miss.exists() || System.currentTimeMillis() - miss.lastModified() > 3 * 86400000L;
    }

    /**
     * Looks the song up on LRCLIB and keeps what it finds, like imported lyrics.
     * Must be called off the main thread. Returns null when nothing was found or the network failed.
     */
    public static Lyrics fetch(Context c, Song s) {
        try {
            String text = Online.lyricsSync(s);
            Lyrics l = text == null ? null : parse(text);
            if (l != null) {
                saveText(c, s, WEB_TAG + '\n' + text);
                l.fromWeb = true;
                return l;
            }
            File miss = missFile(c, s);
            //noinspection ResultOfMethodCallIgnored
            miss.delete();
            //noinspection ResultOfMethodCallIgnored
            miss.createNewFile();
        } catch (Exception ignored) {
            // offline or server busy: try again next time the song plays
        }
        return null;
    }

    public static boolean importFrom(Context c, Song s, Uri uri) {
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            if (in == null) return false;
            String text = read(in);
            if (parse(text) == null) return false;
            try (OutputStream o = new FileOutputStream(importedFile(c, s))) {
                o.write(text.getBytes(StandardCharsets.UTF_8));
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean saveText(Context c, Song s, String text) {
        try (OutputStream o = new FileOutputStream(importedFile(c, s))) {
            o.write(text.getBytes(StandardCharsets.UTF_8));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static String read(InputStream in) throws java.io.IOException {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
        }
        String t = sb.toString();
        if (!t.isEmpty() && t.charAt(0) == (char) 0xFEFF) t = t.substring(1);
        return t;
    }
}
