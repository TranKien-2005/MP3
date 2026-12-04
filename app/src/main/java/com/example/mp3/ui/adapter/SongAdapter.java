package com.example.mp3.ui.adapter;

import android.annotation.SuppressLint;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

import com.example.mp3.R;
import com.example.mp3.data.LibraryStore;
import com.example.mp3.model.Song;
import com.example.mp3.player.PlaybackManager;
import com.example.mp3.ui.view.PlayingIndicator;
import com.example.mp3.util.ArtLoader;
import com.example.mp3.util.Ui;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Song list rows with live "now playing" indicator, favourites mark and optional drag handle. */
public class SongAdapter extends RecyclerView.Adapter<SongAdapter.VH> implements PlaybackManager.Listener {

    public interface Callbacks {
        void onSongClick(int position, Song song);

        void onSongMore(int position, Song song);
    }

    public static final int SUB_ARTIST_ALBUM = 0, SUB_ARTIST_DURATION = 1, SUB_PLAYS = 2, SUB_ALBUM_DURATION = 3;
    public static final int SUB_QUEUE = 4;
    private static final Object PAYLOAD_STATE = new Object();
    private static final Object PAYLOAD_SOURCE = new Object();

    private final List<Song> items = new ArrayList<>();
    private final Map<Song, String> duplicateSources = new HashMap<>();
    private final Callbacks cb;
    private boolean ranked;
    private boolean paper;
    private int subMode = SUB_ARTIST_DURATION;
    private ItemTouchHelper dragHelper;
    private long playingId = Long.MIN_VALUE;
    private final Runnable storeListener = this::refreshState;

    public SongAdapter(Callbacks cb) {
        this.cb = cb;
    }

    public SongAdapter ranked(boolean r) {
        ranked = r;
        return this;
    }

    /** Ink-on-paper colours (for lists printed on a paper sheet, like the queue). */
    public SongAdapter paper(boolean p) {
        paper = p;
        return this;
    }

    public SongAdapter subtitle(int mode) {
        subMode = mode;
        return this;
    }

    public void setDragHelper(ItemTouchHelper h) {
        dragHelper = h;
    }

    @SuppressLint("NotifyDataSetChanged")
    public void setItems(List<Song> list) {
        items.clear();
        items.addAll(list);
        updateDuplicateSources();
        notifyDataSetChanged();
    }

    public List<Song> items() {
        return items;
    }

    public void move(int from, int to) {
        Song s = items.remove(from);
        items.add(to, s);
        notifyItemMoved(from, to);
    }

    public void removeAt(int pos) {
        items.remove(pos);
        notifyItemRemoved(pos);
        if (subMode == SUB_QUEUE) {
            updateDuplicateSources();
            notifyItemRangeChanged(0, items.size(), PAYLOAD_SOURCE);
        }
    }

    private void updateDuplicateSources() {
        duplicateSources.clear();
        if (subMode != SUB_QUEUE) return;

        Map<List<String>, Set<Song>> byVisibleText = new HashMap<>();
        for (Song song : items) {
            List<String> label = Arrays.asList(song.title, artistAndDuration(song));
            byVisibleText.computeIfAbsent(label, key -> new LinkedHashSet<>()).add(song);
        }
        for (Set<Song> copies : byVisibleText.values()) {
            if (copies.size() < 2) continue;

            Map<String, Integer> folderCounts = new HashMap<>();
            for (Song song : copies) folderCounts.merge(song.folder, 1, Integer::sum);
            int copyNumber = 0;
            for (Song song : copies) {
                copyNumber++;
                String source = song.folder;
                if (folderCounts.get(song.folder) > 1) {
                    source = sourceWithinFolder(song, copyNumber);
                }
                duplicateSources.put(song, source);
            }
        }
    }

    private static String sourceWithinFolder(Song song, int copyNumber) {
        if (song.path == null || song.path.isEmpty()) return song.folder + " • #" + copyNumber;
        File file = new File(song.path);
        String parent = file.getParent();
        return file.getName() + " • " + (parent == null ? song.folder : parent);
    }

    private static String artistAndDuration(Song song) {
        if (song.live) return song.artist + " • Trực tiếp";
        return song.artist + " • " + Ui.time(song.duration);
    }

    @Override
    public void onAttachedToRecyclerView(@NonNull RecyclerView rv) {
        PlaybackManager.get().addListener(this);
        LibraryStore.get().addListener(storeListener);
        Song c = PlaybackManager.get().current();
        playingId = c == null ? Long.MIN_VALUE : c.id;
    }

    @Override
    public void onDetachedFromRecyclerView(@NonNull RecyclerView rv) {
        PlaybackManager.get().removeListener(this);
        LibraryStore.get().removeListener(storeListener);
    }

    @Override
    public void onSongChanged(Song song) {
        playingId = song == null ? Long.MIN_VALUE : song.id;
        refreshState();
    }

    @Override
    public void onPlayStateChanged(boolean playing) {
        refreshState();
    }

    private void refreshState() {
        notifyItemRangeChanged(0, items.size(), PAYLOAD_STATE);
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new VH(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_song, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position, @NonNull List<Object> payloads) {
        if (!payloads.isEmpty()) {
            Song song = items.get(position);
            if (payloads.contains(PAYLOAD_SOURCE)) bindSource(h, song);
            bindState(h, song);
            return;
        }
        super.onBindViewHolder(h, position, payloads);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        Song s = items.get(position);
        h.title.setText(s.title);
        String sub;
        switch (subMode) {
            case SUB_ARTIST_ALBUM: sub = s.live ? artistAndDuration(s) : s.artist + " • " + s.album; break;
            case SUB_PLAYS: sub = s.artist + " • " + LibraryStore.get().playCount(s.id) + " lượt nghe"; break;
            case SUB_ALBUM_DURATION: sub = s.album + " • " + Ui.time(s.duration); break;
            default: sub = artistAndDuration(s);
        }
        h.subtitle.setText(sub);
        bindSource(h, s);
        h.rank.setVisibility(ranked ? View.VISIBLE : View.GONE);
        if (ranked) h.rank.setText(String.valueOf(position + 1));
        ArtLoader.load(h.art, s, 160);
        h.itemView.setOnClickListener(v -> {
            int p = h.getBindingAdapterPosition();
            if (p != RecyclerView.NO_POSITION) cb.onSongClick(p, items.get(p));
        });
        h.itemView.setOnLongClickListener(v -> {
            int p = h.getBindingAdapterPosition();
            if (p != RecyclerView.NO_POSITION) {
                Ui.haptic(v);
                cb.onSongMore(p, items.get(p));
            }
            return true;
        });
        h.more.setOnClickListener(v -> {
            int p = h.getBindingAdapterPosition();
            if (p != RecyclerView.NO_POSITION) cb.onSongMore(p, items.get(p));
        });
        if (paper) {
            h.subtitle.setTextColor(0xFF6A5A48);
            h.source.setTextColor(0xFF6A5A48);
            h.rank.setTextColor(0xFFB8432F);
            h.more.setImageTintList(android.content.res.ColorStateList.valueOf(0xFF241C15));
            h.drag.setImageTintList(android.content.res.ColorStateList.valueOf(0xFF241C15));
        }
        h.drag.setVisibility(dragHelper != null ? View.VISIBLE : View.GONE);
        h.more.setVisibility(dragHelper != null ? View.GONE : View.VISIBLE);
        if (dragHelper != null) {
            h.drag.setOnTouchListener((v, e) -> {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) dragHelper.startDrag(h);
                return false;
            });
        }
        bindState(h, s);
    }

    private void bindSource(VH h, Song song) {
        String source = duplicateSources.get(song);
        if (source == null) {
            h.source.setVisibility(View.GONE);
            return;
        }
        h.source.setText(source.equals(song.folder)
                ? h.itemView.getContext().getString(R.string.queue_folder, source)
                : source);
        h.source.setVisibility(View.VISIBLE);
    }

    private void bindState(VH h, Song s) {
        boolean current = s.id == playingId;
        int accent = Ui.accent(h.itemView.getContext());
        if (paper) {
            h.title.setTextColor(current ? 0xFFB8432F : 0xFF241C15);
            h.title.setTypeface(com.example.mp3.util.Fonts.body(h.itemView.getContext(), current));
        } else {
            h.title.setTextColor(current ? accent : h.itemView.getContext().getColor(R.color.text_primary));
        }
        h.overlay.setVisibility(current ? View.VISIBLE : View.GONE);
        h.indicator.setColor(accent);
        h.indicator.setAnimating(current && PlaybackManager.get().isPlaying());
        h.fav.setVisibility(LibraryStore.get().isFavorite(s.id) ? View.VISIBLE : View.GONE);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final ImageView art, more, drag, fav;
        final TextView title, subtitle, source, rank;
        final View overlay;
        final PlayingIndicator indicator;

        VH(View v) {
            super(v);
            art = v.findViewById(R.id.art);
            more = v.findViewById(R.id.more);
            drag = v.findViewById(R.id.drag);
            fav = v.findViewById(R.id.fav_dot);
            title = v.findViewById(R.id.title);
            subtitle = v.findViewById(R.id.subtitle);
            source = v.findViewById(R.id.song_source);
            rank = v.findViewById(R.id.rank);
            overlay = v.findViewById(R.id.playing_overlay);
            indicator = v.findViewById(R.id.indicator);
        }
    }
}
