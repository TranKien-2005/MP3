package com.example.mp3.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AnimationUtils;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.mp3.MainActivity;
import com.example.mp3.R;
import com.example.mp3.data.LibraryStore;
import com.example.mp3.data.MusicRepository;
import com.example.mp3.data.Sources;
import com.example.mp3.model.Group;
import com.example.mp3.model.Playlist;
import com.example.mp3.model.Song;
import com.example.mp3.player.PlaybackManager;
import com.example.mp3.ui.adapter.SongAdapter;
import com.example.mp3.ui.adapter.Tile;
import com.example.mp3.ui.adapter.TileAdapter;
import com.example.mp3.ui.adapter.ViewAdapter;
import com.example.mp3.util.Ui;

import java.util.ArrayList;
import java.util.List;

public class LibraryFragment extends BaseFragment implements MainActivity.Scrollable {

    private static final String[] TABS = {"Playlist", "Bài hát", "Album", "Nghệ sĩ", "Thư mục"};
    private static final String[] SORTS = {"Tên bài hát (A-Z)", "Nghệ sĩ", "Mới thêm", "Thời lượng", "Nghe nhiều nhất"};

    private RecyclerView list;
    private android.widget.LinearLayout tabs;
    private TextView counts;
    private int tab = 1;
    private int sort = 0;
    private final Runnable repoListener = this::render;
    private final Runnable storeListener = () -> {
        if (tab == 0 && isAdded()) render();
    };

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inf, @Nullable ViewGroup parent, @Nullable Bundle b) {
        View v = inf.inflate(R.layout.fragment_library, parent, false);
        list = v.findViewById(R.id.list);
        tabs = v.findViewById(R.id.tabs);
        counts = v.findViewById(R.id.counts);
        Ui.padTop(v.findViewById(R.id.top));
        sort = LibraryStore.get().prefs().getInt("libSort", 0);
        tab = LibraryStore.get().prefs().getInt("libTab", 1);
        // brass label holders, like the drawers of a record cabinet
        for (int i = 0; i < TABS.length; i++) {
            TextView c = new TextView(requireContext());
            c.setText(TABS[i]);
            c.setAllCaps(true);
            c.setGravity(android.view.Gravity.CENTER);
            c.setTextSize(11);
            c.setLetterSpacing(0.06f);
            c.setMaxLines(1);
            c.setTextColor(0xFF2B1D14);
            c.setBackgroundResource(R.drawable.bg_tab_holder);
            c.setTypeface(com.example.mp3.util.Fonts.label(requireContext(), false));
            final int k = i;
            c.setOnClickListener(x -> {
                if (tab == k) return;
                Ui.haptic(x);
                tab = k;
                LibraryStore.get().prefs().edit().putInt("libTab", k).apply();
                markTabs();
                render();
            });
            android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.MATCH_PARENT, 1);
            if (i > 0) lp.setMarginStart(Ui.dp(requireContext(), 5));
            tabs.addView(c, lp);
        }
        markTabs();
        v.findViewById(R.id.settings).setOnClickListener(x -> Sheets.settings(main()));
        v.findViewById(R.id.add).setOnClickListener(x -> Sheets.createPlaylist(requireContext(),
                p -> main().openSource(Sources.PLAYLIST, String.valueOf(p.id))));
        v.findViewById(R.id.sort).setOnClickListener(this::showSort);
        v.findViewById(R.id.upload).setOnClickListener(x -> Sheets.addMusic(main()));
        list.setLayoutAnimation(AnimationUtils.loadLayoutAnimation(requireContext(), R.anim.layout_rise));
        MusicRepository.get().addListener(repoListener);
        LibraryStore.get().addListener(storeListener);
        render();
        return v;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        MusicRepository.get().removeListener(repoListener);
        LibraryStore.get().removeListener(storeListener);
    }

    @Override
    public void scrollToTop() {
        list.smoothScrollToPosition(0);
    }

    private void showSort(View anchor) {
        PopupMenu pm = new PopupMenu(requireContext(), anchor);
        for (int i = 0; i < SORTS.length; i++) {
            pm.getMenu().add(0, i, i, (i == sort ? "• " : "   ") + SORTS[i]);
        }
        pm.setOnMenuItemClickListener(item -> {
            sort = item.getItemId();
            LibraryStore.get().prefs().edit().putInt("libSort", sort).apply();
            if (tab != 1) {
                tab = 1;
                markTabs();
            }
            render();
            return true;
        });
        pm.show();
    }

    private void markTabs() {
        for (int i = 0; i < tabs.getChildCount(); i++) {
            TextView c = (TextView) tabs.getChildAt(i);
            boolean on = i == tab;
            c.setSelected(on);
            c.setTypeface(com.example.mp3.util.Fonts.label(requireContext(), on));
            c.setContentDescription(TABS[i] + (on ? ", đang mở" : ""));
        }
    }

    private void render() {
        if (list == null) return;
        MusicRepository repo = MusicRepository.get();
        if (counts != null) {
            counts.setText(repo.songs().size() + " bài · " + repo.albums().size() + " album · "
                    + repo.artists().size() + " nghệ sĩ");
        }
        switch (tab) {
            case 0: playlists(); break;
            case 1: songs(repo); break;
            case 2: {
                GridLayoutManager gl = new GridLayoutManager(requireContext(), 2);
                list.setLayoutManager(gl);
                list.setPadding(Ui.dp(requireContext(), 14), Ui.dp(requireContext(), 12), Ui.dp(requireContext(), 14), Ui.dp(requireContext(), 190));
                TileAdapter a = new TileAdapter(TileAdapter.GRID);
                a.setItems(albumTiles(repo.albums(), Integer.MAX_VALUE));
                list.setAdapter(a);
                break;
            }
            case 3: {
                list.setLayoutManager(new GridLayoutManager(requireContext(), 3));
                list.setPadding(Ui.dp(requireContext(), 10), Ui.dp(requireContext(), 12), Ui.dp(requireContext(), 0), Ui.dp(requireContext(), 190));
                TileAdapter a = new TileAdapter(TileAdapter.ARTIST);
                a.setItems(artistTiles(repo.artists(), Integer.MAX_VALUE));
                list.setAdapter(a);
                break;
            }
            default: {
                list.setLayoutManager(new LinearLayoutManager(requireContext()));
                list.setPadding(0, Ui.dp(requireContext(), 6), 0, Ui.dp(requireContext(), 190));
                List<Tile> tiles = new ArrayList<>();
                for (Group g : repo.folders()) {
                    tiles.add(new Tile(g.title, g.subtitle, g.cover()).icon(R.drawable.ic_folder, g.title)
                            .click(() -> main().openSource(Sources.FOLDER, g.key)));
                }
                TileAdapter a = new TileAdapter(TileAdapter.ROW);
                a.setItems(tiles);
                list.setAdapter(a);
            }
        }
        list.scheduleLayoutAnimation();
    }

    private void songs(MusicRepository repo) {
        list.setLayoutManager(new LinearLayoutManager(requireContext()));
        list.setPadding(0, 0, 0, Ui.dp(requireContext(), 190));
        List<Song> songs = repo.sorted(sort);
        View header = LayoutInflater.from(requireContext()).inflate(R.layout.view_list_header, list, false);
        ((TextView) header.findViewById(R.id.count)).setText(songs.size() + " bài hát • " + SORTS[sort]);
        header.findViewById(R.id.shuffle).setOnClickListener(v -> {
            Ui.bounce(v);
            PlaybackManager.get().shuffleAll(songs, "Tất cả bài hát");
        });
        SongAdapter a = new SongAdapter(new SongAdapter.Callbacks() {
            @Override
            public void onSongClick(int position, Song song) {
                PlaybackManager.get().playQueue(songs, position, "Tất cả bài hát");
            }

            @Override
            public void onSongMore(int position, Song song) {
                main().showOptions(song);
            }
        }).subtitle(sort == 4 ? SongAdapter.SUB_PLAYS : SongAdapter.SUB_ARTIST_DURATION);
        a.setItems(songs);
        list.setAdapter(new ConcatAdapter(new ViewAdapter(header), a));
    }

    private void playlists() {
        list.setLayoutManager(new LinearLayoutManager(requireContext()));
        list.setPadding(0, Ui.dp(requireContext(), 6), 0, Ui.dp(requireContext(), 190));
        MusicRepository repo = MusicRepository.get();
        LibraryStore st = LibraryStore.get();
        List<Tile> tiles = new ArrayList<>();
        tiles.add(new Tile("Tạo playlist mới", "Gom những bài bạn yêu thích", null).icon(R.drawable.ic_add, "create-new")
                .click(() -> Sheets.createPlaylist(requireContext(),
                        p -> main().openSource(Sources.PLAYLIST, String.valueOf(p.id)))));
        tiles.add(new Tile("Bài hát đã thích", st.favorites().size() + " bài hát • Tự động", null)
                .icon(R.drawable.ic_heart, "favorites-xx").click(() -> main().openSource(Sources.FAVORITES, "")));
        for (Playlist p : st.playlists()) {
            List<Song> songs = repo.byIds(p.songIds);
            Tile t = new Tile(p.name, songs.size() + " bài hát", songs.isEmpty() ? null : songs.get(0));
            if (songs.isEmpty()) t.icon(R.drawable.ic_queue, p.name);
            t.click(() -> main().openSource(Sources.PLAYLIST, String.valueOf(p.id)));
            t.longClick(() -> Sheets.confirm(requireContext(), "Xoá playlist?", "\"" + p.name + "\" sẽ bị xoá vĩnh viễn.",
                    "Xoá", () -> st.deletePlaylist(p)));
            tiles.add(t);
        }
        tiles.add(new Tile("Nghe nhiều nhất", "Top 50 của bạn • Tự động", null).icon(R.drawable.ic_fire, "most-played-1")
                .click(() -> main().openSource(Sources.MOST, "")));
        tiles.add(new Tile("Nghe gần đây", "Lịch sử nghe • Tự động", null).icon(R.drawable.ic_history, "recent-2")
                .click(() -> main().openSource(Sources.RECENT, "")));
        tiles.add(new Tile("Mới thêm gần đây", "50 bài mới nhất • Tự động", null).icon(R.drawable.ic_sparkle, "new-added-77")
                .click(() -> main().openSource(Sources.NEW, "")));
        TileAdapter a = new TileAdapter(TileAdapter.ROW);
        a.setItems(tiles);
        list.setAdapter(a);
    }
}
