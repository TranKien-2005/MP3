package com.example.mp3.model;

import java.util.ArrayList;
import java.util.List;

/** A named collection of songs: album, artist, folder or generated mix. */
public final class Group {
    public static final int ALBUM = 1, ARTIST = 2, FOLDER = 3, MIX = 4;

    public final int kind;
    public final String key;
    public final String title;
    public String subtitle;
    public final List<Song> songs = new ArrayList<>();

    public Group(int kind, String key, String title) {
        this.kind = kind;
        this.key = key;
        this.title = title;
    }

    public Song cover() {
        return songs.isEmpty() ? null : songs.get(0);
    }

    public long totalDuration() {
        long t = 0;
        for (Song s : songs) t += s.duration;
        return t;
    }
}
