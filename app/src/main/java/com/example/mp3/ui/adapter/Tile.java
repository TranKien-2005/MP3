package com.example.mp3.ui.adapter;

import com.example.mp3.model.Song;

/** A generic card / row entry (album, artist, playlist, mix, shortcut...). */
public class Tile {
    public final String title;
    public final String subtitle;
    public final Song cover;
    public int icon;
    /** Gradient seed for icon tiles without art. */
    public String gradientSeed;
    public String badge;
    public Runnable onClick, onPlay, onLongClick;

    public Tile(String title, String subtitle, Song cover) {
        this.title = title;
        this.subtitle = subtitle;
        this.cover = cover;
    }

    public Tile icon(int res, String seed) {
        icon = res;
        gradientSeed = seed;
        return this;
    }

    public Tile badge(String b) {
        badge = b;
        return this;
    }

    public Tile click(Runnable r) {
        onClick = r;
        return this;
    }

    public Tile play(Runnable r) {
        onPlay = r;
        return this;
    }

    public Tile longClick(Runnable r) {
        onLongClick = r;
        return this;
    }
}
