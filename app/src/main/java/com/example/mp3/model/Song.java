package com.example.mp3.model;

import androidx.annotation.NonNull;

import org.json.JSONObject;

/** Immutable description of one playable track: a file on the device, a stream, or a live station. */
public final class Song {
    public final long id;
    public final String title;
    public final String artist;
    public final String album;
    public final long albumId;
    public final long duration;
    public final String uri;
    public final String path;
    public final long dateAdded;
    public final int year;
    public final long size;
    public final String folder;
    /** Asset path of bundled lyrics (demo tracks only), may be null. */
    public final String lrcAsset;

    /** "audius:&lt;id&gt;" or "radio:&lt;uuid&gt;" for songs that come from the internet, else null. */
    public final String onlineKey;
    /** Cover picture on the web (online songs only), may be null. */
    public final String artUrl;
    /** A live radio broadcast: no duration, no seeking, never "finishes". */
    public final boolean live;
    /** Genre or station tags, used to continue playing similar music. */
    public final String genre;
    /** Online songs that the artist allows to be downloaded. */
    public final boolean downloadable;

    public Song(long id, String title, String artist, String album, long albumId, long duration,
                String uri, String path, long dateAdded, int year, long size, String folder,
                String lrcAsset) {
        this(id, title, artist, album, albumId, duration, uri, path, dateAdded, year, size, folder, lrcAsset,
                null, null, false, null, false);
    }

    private Song(long id, String title, String artist, String album, long albumId, long duration,
                 String uri, String path, long dateAdded, int year, long size, String folder,
                 String lrcAsset, String onlineKey, String artUrl, boolean live, String genre,
                 boolean downloadable) {
        this.id = id;
        this.title = title == null || title.isEmpty() ? "Không rõ tên" : title;
        this.artist = artist == null || artist.isEmpty() || "<unknown>".equals(artist)
                ? "Nghệ sĩ không rõ" : artist;
        this.album = album == null || album.isEmpty() ? "Album không rõ" : album;
        this.albumId = albumId;
        this.duration = duration;
        this.uri = uri;
        this.path = path;
        this.dateAdded = dateAdded;
        this.year = year;
        this.size = size;
        this.folder = folder == null || folder.isEmpty() ? "Khác" : folder;
        this.lrcAsset = lrcAsset;
        this.onlineKey = onlineKey;
        this.artUrl = artUrl == null || artUrl.isEmpty() ? null : artUrl;
        this.live = live;
        this.genre = genre;
        this.downloadable = downloadable;
    }

    /** Stable negative id for an online key, far away from device files (-1000…-101000). */
    public static long idForKey(String key) {
        return -(1_000_000L + (key.hashCode() & 0x7fffffffL));
    }

    /** A full track streamed from the internet. */
    public static Song stream(String key, String title, String artist, String album, long durationMs,
                              String streamUrl, String artUrl, String genre, int year, boolean downloadable) {
        return new Song(idForKey(key), title, artist, album, -1, durationMs, streamUrl, null,
                System.currentTimeMillis(), year, 0, "Trực tuyến", null, key, artUrl, false, genre, downloadable);
    }

    /** A live radio station. */
    public static Song station(String key, String name, String place, String streamUrl, String logoUrl, String tags) {
        return new Song(idForKey(key), name, place, "Phát thanh trực tiếp", -1, 0, streamUrl, null,
                System.currentTimeMillis(), 0, 0, "Đài phát thanh", null, key, logoUrl, true, tags, false);
    }

    public boolean isDemo() {
        return id < 0 && lrcAsset != null;
    }

    public boolean isOnline() {
        return onlineKey != null;
    }

    /** Songs whose plays are written into history and statistics. */
    public boolean isTracked() {
        return id > -1000 || isOnline();
    }

    /** Stable key for artwork caching: songs on the same album share art. */
    public String artKey() {
        if (artUrl != null) return "u" + artUrl.hashCode();
        return albumId > 0 ? "a" + albumId : "s" + id + uri.hashCode();
    }

    // ------------------------------------------------------------------ persistence of online songs

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("key", onlineKey);
            o.put("title", title);
            o.put("artist", artist);
            o.put("album", album);
            o.put("dur", duration);
            o.put("uri", uri);
            o.put("art", artUrl == null ? "" : artUrl);
            o.put("live", live);
            o.put("genre", genre == null ? "" : genre);
            o.put("year", year);
            o.put("dl", downloadable);
            o.put("added", dateAdded);
        } catch (Exception ignored) {
        }
        return o;
    }

    public static Song fromJson(JSONObject o) {
        String key = o.optString("key", null);
        if (key == null || key.isEmpty()) return null;
        return new Song(idForKey(key), o.optString("title"), o.optString("artist"), o.optString("album"), -1,
                o.optLong("dur"), o.optString("uri"), null, o.optLong("added", System.currentTimeMillis()),
                o.optInt("year"), 0, o.optBoolean("live") ? "Đài phát thanh" : "Trực tuyến", null, key,
                o.optString("art"), o.optBoolean("live"), o.optString("genre"), o.optBoolean("dl"));
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Song && ((Song) o).id == id;
    }

    @Override
    public int hashCode() {
        return Long.hashCode(id);
    }

    @NonNull
    @Override
    public String toString() {
        return title + " - " + artist;
    }
}
