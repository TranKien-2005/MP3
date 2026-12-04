package com.example.mp3.data;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import com.example.mp3.model.Song;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Music from the internet, only from open and free public APIs:
 * <ul>
 *   <li><b>Audius</b> (api.audius.co): independent artists publish full tracks there and allow apps
 *   to stream them. No key is needed, only an app name.</li>
 *   <li><b>Radio Browser</b> (radio-browser.info): a community list of ~50 000 live radio stations.</li>
 *   <li><b>LRCLIB</b> (lrclib.net): a free, open database of time-synced lyrics.</li>
 * </ul>
 * All calls run on a background thread and answer on the main thread.
 */
public final class Online {

    public interface Callback<T> {
        void done(T result, String error);
    }

    public static final String APP = "AuroraMusic";
    private static final String UA = "AuroraMusic/1.0 (Android; Phong nghe xua)";
    private static final String AUDIUS = "https://api.audius.co/v1";
    private static final String[] RADIO_HOSTS = {
            "https://de1.api.radio-browser.info", "https://de2.api.radio-browser.info",
            "https://all.api.radio-browser.info"};
    private static final String LRCLIB = "https://lrclib.net/api";

    /** Audius genre names, as the API expects them ("" = every genre). */
    public static final String[] GENRES = {"", "Lo-Fi", "Electronic", "Hip-Hop/Rap", "Pop", "R&B/Soul",
            "Acoustic", "Alternative", "Jazz", "Ambient", "Classical"};
    public static final String[] GENRE_NAMES = {"Tất cả", "Lo-fi", "Điện tử", "Hip-hop", "Pop", "R&B",
            "Mộc", "Alternative", "Jazz", "Ambient", "Cổ điển"};

    private static final ExecutorService NET = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile int radioHost = 0;

    private Online() {
    }

    // ------------------------------------------------------------------ plumbing

    public static boolean connected(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return true;
            Network n = cm.getActiveNetwork();
            if (n == null) return false;
            NetworkCapabilities nc = cm.getNetworkCapabilities(n);
            return nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Exception e) {
            return true;
        }
    }

    private interface Job<T> {
        T run() throws Exception;
    }

    private static <T> void async(Job<T> job, Callback<T> cb) {
        NET.execute(() -> {
            T res = null;
            String err = null;
            try {
                res = job.run();
            } catch (java.net.UnknownHostException e) {
                err = "Không có mạng";
            } catch (java.net.SocketTimeoutException e) {
                err = "Máy chủ trả lời chậm, thử lại nhé";
            } catch (Exception e) {
                err = "Không kết nối được máy chủ";
            }
            final T r = res;
            final String e = err;
            MAIN.post(() -> cb.done(r, e));
        });
    }

    /** GET a URL and return the body, or null for "404 not found". */
    static String get(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        // Audius answers big lists slowly (10 s for 40 tracks): keep pages small, wait long enough
        c.setReadTimeout(25000);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept", "application/json");
        try {
            int code = c.getResponseCode();
            if (code == 404) return null;
            if (code >= 400) throw new IOException("HTTP " + code);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[16 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                return bo.toString(StandardCharsets.UTF_8.name());
            }
        } finally {
            c.disconnect();
        }
    }

    static String enc(String s) {
        return Uri.encode(s == null ? "" : s);
    }

    // ------------------------------------------------------------------ Audius: full tracks

    /** This week's most played tracks, optionally of one genre. */
    public static void trending(String genre, Callback<List<Song>> cb) {
        async(() -> trendingSync(genre, null), cb);
    }

    static List<Song> trendingSync(String genre, Collection<Long> exclude) throws IOException {
        String url = AUDIUS + "/tracks/trending?app_name=" + APP + "&time=week&limit=24";
        if (genre != null && !genre.isEmpty()) url += "&genre=" + enc(genre);
        return tracks(get(url), exclude);
    }

    public static void searchTracks(String q, Callback<List<Song>> cb) {
        async(() -> tracks(get(AUDIUS + "/tracks/search?app_name=" + APP + "&limit=24&query=" + enc(q)), null), cb);
    }

    private static List<Song> tracks(String json, Collection<Long> exclude) throws IOException {
        List<Song> out = new ArrayList<>();
        if (json == null) return out;
        try {
            JSONArray a = new JSONObject(json).optJSONArray("data");
            if (a == null) return out;
            for (int i = 0; i < a.length(); i++) {
                JSONObject t = a.getJSONObject(i);
                if (!t.optBoolean("is_streamable", true) || t.optBoolean("is_delete")) continue;
                JSONObject access = t.optJSONObject("access");
                if (access != null && !access.optBoolean("stream", true)) continue;
                String id = t.getString("id");
                JSONObject user = t.optJSONObject("user");
                JSONObject art = t.optJSONObject("artwork");
                String artUrl = art == null ? null : art.optString("480x480", art.optString("150x150", null));
                String genre = t.optString("genre", "");
                String date = t.optString("release_date", "");
                int year = 0;
                if (date.length() >= 4) {
                    try {
                        year = Integer.parseInt(date.substring(0, 4));
                    } catch (NumberFormatException ignored) {
                    }
                }
                Song s = Song.stream("audius:" + id, t.optString("title"),
                        user == null ? "" : user.optString("name"),
                        genre.isEmpty() ? "Audius" : "Audius · " + genre,
                        t.optLong("duration") * 1000L,
                        AUDIUS + "/tracks/" + id + "/stream?app_name=" + APP,
                        artUrl, genre, year, t.optBoolean("is_downloadable"));
                if (exclude != null && exclude.contains(s.id)) continue;
                out.add(s);
            }
        } catch (Exception e) {
            throw new IOException(e);
        }
        return out;
    }

    /** Direct file link for tracks the artist allows to download, else null. */
    public static String downloadUrl(Song s) {
        if (s == null || !s.downloadable || s.onlineKey == null || !s.onlineKey.startsWith("audius:")) return null;
        return AUDIUS + "/tracks/" + s.onlineKey.substring(7) + "/download?app_name=" + APP;
    }

    /** More tracks like this online one (same genre), for "keep playing" when the queue ends. */
    public static void moreLike(Song s, Collection<Long> exclude, Callback<List<Song>> cb) {
        async(() -> {
            List<Song> l = trendingSync(s.genre, exclude);
            if (l.isEmpty()) l = trendingSync(null, exclude);
            java.util.Collections.shuffle(l);
            return l.size() > 15 ? new ArrayList<>(l.subList(0, 15)) : l;
        }, cb);
    }

    // ------------------------------------------------------------------ Radio Browser: live stations

    /** A band of the radio: a named filter on the station list. */
    public static final class Band {
        public final String name, param, value;

        Band(String name, String param, String value) {
            this.name = name;
            this.param = param;
            this.value = value;
        }
    }

    public static final Band[] BANDS = {
            new Band("Việt Nam", "countrycode", "VN"),
            new Band("Thịnh hành", "top", ""),
            new Band("Lo-fi", "tag", "lofi"),
            new Band("Jazz", "tag", "jazz"),
            new Band("Cổ điển", "tag", "classical"),
            new Band("K-pop", "tag", "kpop"),
            new Band("Tin tức", "tag", "news"),
    };

    public static void stations(Band band, Callback<List<Song>> cb) {
        async(() -> {
            if ("top".equals(band.param)) return stationList(radio("/json/stations/topclick/40?hidebroken=true"));
            return stationList(radio("/json/stations/search?" + band.param + "=" + enc(band.value)
                    + "&hidebroken=true&order=" + ("countrycode".equals(band.param) ? "votes" : "clickcount")
                    + "&reverse=true&limit=40"));
        }, cb);
    }

    public static void searchStations(String q, Callback<List<Song>> cb) {
        async(() -> stationList(radio("/json/stations/search?name=" + enc(q)
                + "&hidebroken=true&order=clickcount&reverse=true&limit=30")), cb);
    }

    /** Radio Browser counts a "click" when someone tunes in; it keeps the popular list honest. */
    public static void reportClick(Song s) {
        if (s == null || s.onlineKey == null || !s.onlineKey.startsWith("radio:")) return;
        NET.execute(() -> {
            try {
                radio("/json/url/" + enc(s.onlineKey.substring(6)));
            } catch (Exception ignored) {
            }
        });
    }

    /** Tries each mirror in turn and remembers the one that answered. */
    private static String radio(String path) throws IOException {
        IOException last = null;
        for (int i = 0; i < RADIO_HOSTS.length; i++) {
            int h = (radioHost + i) % RADIO_HOSTS.length;
            try {
                String body = get(RADIO_HOSTS[h] + path);
                radioHost = h;
                return body;
            } catch (IOException e) {
                last = e;
            }
        }
        throw last == null ? new IOException("no host") : last;
    }

    private static List<Song> stationList(String json) throws IOException {
        List<Song> out = new ArrayList<>();
        if (json == null) return out;
        Set<String> seen = new HashSet<>();
        try {
            JSONArray a = new JSONArray(json);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                String url = o.optString("url_resolved", "");
                if (url.isEmpty()) url = o.optString("url", "");
                String name = o.optString("name", "").trim();
                if (url.isEmpty() || name.isEmpty()) continue;
                // the same station is often listed twice
                if (!seen.add(name.toLowerCase(Locale.ROOT))) continue;
                String country = o.optString("country", "");
                String tags = o.optString("tags", "");
                String codec = o.optString("codec", "");
                int kbps = o.optInt("bitrate");
                StringBuilder place = new StringBuilder();
                if (!country.isEmpty()) place.append(country.equals("Viet Nam") || country.equals("Vietnam") ? "Việt Nam" : country);
                if (!codec.isEmpty() && !codec.equalsIgnoreCase("UNKNOWN")) {
                    place.append(place.length() > 0 ? " · " : "").append(codec);
                    if (kbps > 0) place.append(' ').append(kbps).append(" kbps");
                }
                out.add(Song.station("radio:" + o.optString("stationuuid", name), name,
                        place.length() == 0 ? "Đài trực tuyến" : place.toString(), url,
                        o.optString("favicon", ""), tags));
            }
        } catch (Exception e) {
            throw new IOException(e);
        }
        return out;
    }

    // ------------------------------------------------------------------ LRCLIB: lyrics

    /**
     * Finds lyrics for a song: synced (LRC) text when possible, else plain text, else null.
     * Blocking: call from a background thread.
     */
    public static String lyricsSync(Song s) throws IOException {
        if (s.live) return null;
        String title = cleanTitle(s.title);
        boolean knownArtist = !s.artist.equals("Nghệ sĩ không rõ");
        String r = knownArtist ? lookup(title, s.artist, s.duration) : null;
        int dash = title.indexOf(" - ");
        if (r == null && dash > 0) {
            // names like "Artist - Title" or "Title - Artist" (files, re-uploads): try both ways round
            String a = title.substring(0, dash).trim(), b = title.substring(dash + 3).trim();
            r = lookup(b, a, s.duration);
            if (r == null) r = lookup(a, b, s.duration);
        }
        if (r == null && !knownArtist && dash < 0) r = lookup(title, null, s.duration);
        return r;
    }

    private static String lookup(String title, String artist, long durationMs) throws IOException {
        // LRCLIB only matches Vietnamese without accents ("lac troi", not "Lạc Trôi")
        String json = null;
        boolean loose = artist == null;
        if (artist != null) json = get(LRCLIB + "/search?track_name=" + enc(fold(title)) + "&artist_name=" + enc(fold(artist)));
        if (empty(json)) {
            json = get(LRCLIB + "/search?q=" + enc(fold(title)));
            loose = true;
        }
        if (empty(json)) return null;
        try {
            JSONArray a = new JSONArray(json);
            double want = durationMs / 1000.0;
            String wantTitle = MusicRepository.norm(title);
            String plainNear = null, plainSame = null;
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                if (o.optBoolean("instrumental")) continue;
                String synced = o.isNull("syncedLyrics") ? null : o.optString("syncedLyrics", null);
                String plain = o.isNull("plainLyrics") ? null : o.optString("plainLyrics", null);
                double d = o.optDouble("duration", 0);
                boolean same = MusicRepository.norm(o.optString("trackName")).equals(wantTitle);
                // a title-only search may hit another song: then the title has to match exactly
                if (loose && !same) continue;
                boolean near = want <= 0 || d <= 0 || Math.abs(d - want) <= 4;
                if (near && synced != null && !synced.trim().isEmpty()) return synced;
                if (near && plainNear == null && plain != null && !plain.trim().isEmpty()) plainNear = plain;
                if (same && plainSame == null && plain != null && !plain.trim().isEmpty()) plainSame = plain;
            }
            // a different length means another cut of the song: keep the words, drop the timing
            return plainNear != null ? plainNear : plainSame;
        } catch (Exception e) {
            throw new IOException(e);
        }
    }

    private static boolean empty(String json) {
        return json == null || json.trim().equals("[]");
    }

    /** Drops accents from Latin letters only ("Sơn Tùng" → "Son Tung"); other scripts stay as they are. */
    static String fold(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == 'đ') sb.append('d');
            else if (cp == 'Đ') sb.append('D');
            else if (cp < 0x250 || (cp >= 0x1E00 && cp <= 0x1EFF)) {
                String d = java.text.Normalizer.normalize(new String(Character.toChars(cp)), java.text.Normalizer.Form.NFD);
                sb.append(d.replaceAll("\\p{M}", ""));
            } else sb.appendCodePoint(cp);
        }
        return sb.toString();
    }

    /** "Hãy Trao Cho Anh (Official MV) [Lyrics]" → "Hãy Trao Cho Anh". */
    static String cleanTitle(String t) {
        String s = t.replaceAll("[\\(\\[\\{][^\\)\\]\\}]*[\\)\\]\\}]", " ");
        s = s.replaceAll("(?i)\\b(official|lyrics?|mv|audio|video|karaoke|remix|hd|4k)\\b.*$", " ");
        s = s.replaceAll("(?i)\\s(ft\\.?|feat\\.?)\\s.*$", " ");
        s = s.replace('_', ' ').replaceAll("\\s+", " ").trim();
        // trim dangling separators left behind
        s = s.replaceAll("^[-–|·\\s]+|[-–|·\\s]+$", "");
        return s.isEmpty() ? t : s;
    }
}
