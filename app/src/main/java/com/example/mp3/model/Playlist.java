package com.example.mp3.model;

import java.util.ArrayList;
import java.util.List;

public final class Playlist {
    public final long id;
    public String name;
    public final long created;
    public final List<Long> songIds = new ArrayList<>();

    public Playlist(long id, String name, long created) {
        this.id = id;
        this.name = name;
        this.created = created;
    }
}
