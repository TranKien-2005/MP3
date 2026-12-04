package com.example.mp3.ui;

import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AnimationUtils;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.mp3.R;
import com.example.mp3.data.LibraryStore;
import com.example.mp3.data.MusicRepository;
import com.example.mp3.data.Sources;
import com.example.mp3.model.Song;
import com.example.mp3.player.PlaybackManager;
import com.example.mp3.ui.adapter.SongAdapter;
import com.example.mp3.ui.adapter.ViewAdapter;
import com.example.mp3.ui.view.PlayPauseView;
import com.example.mp3.util.ArtLoader;
import com.example.mp3.util.ColorUtil;
import com.example.mp3.util.Ui;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;

/** A collection screen: album, artist, playlist, mix, smart list… */
public class DetailFragment extends BaseFragment implements PlaybackManager.Listener {

    public static DetailFragment newInstance(int type, String key) {
        DetailFragment f = new DetailFragment();
        Bundle b = new Bundle();
        b.putInt("type", type);
        b.putString("key", key);
        f.setArguments(b);
        return f;
    }

    private int type;
    private String key;
    private Sources.Result data;
    private RecyclerView list;
    private View header, toolbar, backdrop;
    private TextView toolbarTitle;
    private PlayPauseView play;
    private SongAdapter adapter;
    private int bgColor = 0xFF1D1D2B;
    private int scrolled;
    private final Runnable storeListener = () -> {
        if (type == Sources.FAVORITES || type == Sources.PLAYLIST) reload();
    };

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inf, @Nullable ViewGroup parent, @Nullable Bundle b) {
        View v = inf.inflate(R.layout.fragment_detail, parent, false);
        type = requireArguments().getInt("type");
        key = requireArguments().getString("key");
        list = v.findViewById(R.id.list);
        toolbar = v.findViewById(R.id.toolbar);
        toolbarTitle = v.findViewById(R.id.toolbar_title);
        backdrop = v.findViewById(R.id.backdrop);
        Ui.padTop(toolbar);
        v.findViewById(R.id.back).setOnClickListener(x -> requireActivity().getOnBackPressedDispatcher().onBackPressed());
        v.findViewById(R.id.menu).setOnClickListener(this::menu);
        list.setLayoutManager(new LinearLayoutManager(requireContext()));

        header = inf.inflate(R.layout.view_detail_header, list, false);
        play = header.findViewById(R.id.play);
        play.setColors(Ui.accent(requireContext()), 0xFF000000);

        adapter = new SongAdapter(new SongAdapter.Callbacks() {
            @Override
            public void onSongClick(int position, Song song) {
                PlaybackManager.get().playQueue(adapter.items(), position, data.title);
            }

            @Override
            public void onSongMore(int position, Song song) {
                if (data.editable && data.playlist != null) {
                    Sheets.songOptions(main(), song, "Xoá khỏi playlist", () ->
                            LibraryStore.get().removeFromPlaylist(data.playlist, song.id));
                } else if (type == Sources.FAVORITES) {
                    Sheets.songOptions(main(), song);
                } else {
                    main().showOptions(song);
                }
            }
        });
        list.setAdapter(new ConcatAdapter(new ViewAdapter(header), adapter));
        list.setLayoutAnimation(AnimationUtils.loadLayoutAnimation(requireContext(), R.anim.layout_rise));
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                scrolled += dy;
                onScroll();
            }
        });
        reload();
        setupButtons();
        if (type == Sources.PLAYLIST) enableEditing();
        LibraryStore.get().addListener(storeListener);
        PlaybackManager.get().addListener(this);
        return v;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        LibraryStore.get().removeListener(storeListener);
        PlaybackManager.get().removeListener(this);
    }

    private void reload() {
        data = Sources.resolve(type, key);
        adapter.ranked(data.ranked).subtitle(data.ranked ? SongAdapter.SUB_PLAYS
                : type == Sources.ALBUM ? SongAdapter.SUB_ARTIST_DURATION : SongAdapter.SUB_ARTIST_DURATION);
        adapter.setItems(data.songs);
        ((TextView) header.findViewById(R.id.caption)).setText(data.caption);
        ((TextView) header.findViewById(R.id.title)).setText(data.title);
        ((TextView) header.findViewById(R.id.subtitle)).setText(data.subtitle);
        toolbarTitle.setText(data.title);
        ImageView art = header.findViewById(R.id.art);
        if (type == Sources.ARTIST) {
            ((com.google.android.material.imageview.ShapeableImageView) art).setShapeAppearanceModel(
                    com.google.android.material.shape.ShapeAppearanceModel.builder()
                            .setAllCornerSizes(new com.google.android.material.shape.RelativeCornerSize(0.5f)).build());
        }
        Song cover = data.songs.isEmpty() ? null : data.songs.get(0);
        if (cover == null || type == Sources.FAVORITES || type == Sources.MOST || type == Sources.RECENT) {
            String seed = type == Sources.FAVORITES ? "favorites-xx" : type == Sources.MOST ? "most-played-1"
                    : type == Sources.RECENT ? "recent-2" : data.title;
            android.graphics.Bitmap g = ArtLoader.generated(seed, 400);
            art.setImageBitmap(g);
            tint(g);
        } else {
            ArtLoader.load(requireContext(), cover, 800, (b, real) -> {
                if (!isAdded()) return;
                art.setImageBitmap(b);
                tint(b);
            });
        }
        bindPlay();
        if (data.songs.isEmpty()) {
            ((TextView) header.findViewById(R.id.subtitle)).setText(
                    type == Sources.PLAYLIST ? "Playlist trống — chạm biểu tượng ≡+ để thêm bài hát"
                            : type == Sources.FAVORITES ? "Chạm trái tim ở trình phát để thêm bài bạn thích"
                            : "Chưa có bài hát nào");
        }
    }

    private void tint(android.graphics.Bitmap b) {
        int[] c = ColorUtil.extract(b);
        bgColor = ColorUtil.darken(c[0], 0.55f);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{bgColor, ColorUtil.withAlpha(ColorUtil.darken(bgColor, 0.7f), 0.55f), 0x003B2416});
        backdrop.setBackground(g);
        backdrop.setAlpha(0f);
        backdrop.animate().alpha(1f).setDuration(500).start();
        play.setColors(Ui.accent(requireContext()), 0xFF241C15);
        onScroll();
    }

    private void onScroll() {
        float t = Math.min(1f, scrolled / (float) Ui.dp(requireContext(), 260));
        View art = header.findViewById(R.id.art);
        art.setScaleX(1f - 0.25f * t);
        art.setScaleY(1f - 0.25f * t);
        art.setAlpha(1f - t * 0.8f);
        art.setTranslationY(scrolled * 0.35f);
        backdrop.setTranslationY(-scrolled * 0.5f);
        float tb = Math.max(0f, Math.min(1f, (scrolled - Ui.dp(requireContext(), 220)) / (float) Ui.dp(requireContext(), 60)));
        toolbarTitle.setAlpha(tb);
        toolbar.setBackgroundColor(ColorUtil.withAlpha(ColorUtil.darken(bgColor, 0.8f), tb * 0.96f));
    }

    private void setupButtons() {
        play.setOnClickListener(v -> {
            Ui.haptic(v);
            PlaybackManager pm = PlaybackManager.get();
            if (isThisPlaying()) pm.toggle();
            else if (!data.songs.isEmpty()) pm.playQueue(data.songs, 0, data.title);
        });
        header.findViewById(R.id.shuffle).setOnClickListener(v -> {
            Ui.bounce(v);
            if (!data.songs.isEmpty()) PlaybackManager.get().shuffleAll(data.songs, data.title);
        });
        header.findViewById(R.id.add_to).setOnClickListener(v -> {
            if (type == Sources.PLAYLIST) pickSongs();
            else if (!data.songs.isEmpty()) Sheets.addToPlaylist(main(), data.songs);
        });
        header.findViewById(R.id.queue_all).setOnClickListener(v -> {
            if (data.songs.isEmpty()) return;
            Ui.bounce(v);
            PlaybackManager.get().addAllToQueue(data.songs);
            Sheets.toast(requireContext(), "Đã thêm " + data.songs.size() + " bài vào hàng đợi");
        });
    }

    private boolean isThisPlaying() {
        PlaybackManager pm = PlaybackManager.get();
        return data.title != null && data.title.equals(pm.source()) && pm.current() != null
                && data.songs.contains(pm.current());
    }

    private void bindPlay() {
        play.setPlaying(isThisPlaying() && PlaybackManager.get().isPlaying(), true);
    }

    @Override
    public void onSongChanged(Song song) {
        bindPlay();
    }

    @Override
    public void onPlayStateChanged(boolean playing) {
        bindPlay();
    }

    private void menu(View anchor) {
        PopupMenu pm = new PopupMenu(requireContext(), anchor);
        pm.getMenu().add(0, 1, 0, "Phát tiếp theo (tất cả)");
        pm.getMenu().add(0, 2, 1, "Thêm vào playlist");
        if (type == Sources.PLAYLIST) {
            pm.getMenu().add(0, 3, 2, "Thêm bài hát…");
            pm.getMenu().add(0, 4, 3, "Đổi tên playlist");
            pm.getMenu().add(0, 5, 4, "Xoá playlist");
        }
        pm.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1: {
                    List<Song> rev = new ArrayList<>(data.songs);
                    java.util.Collections.reverse(rev);
                    for (Song s : rev) PlaybackManager.get().playNext(s);
                    Sheets.toast(requireContext(), "Sẽ phát tiếp " + data.songs.size() + " bài");
                    break;
                }
                case 2:
                    if (!data.songs.isEmpty()) Sheets.addToPlaylist(main(), data.songs);
                    break;
                case 3:
                    pickSongs();
                    break;
                case 4:
                    Sheets.nameDialog(requireContext(), "Đổi tên playlist", data.playlist.name, "Lưu",
                            n -> LibraryStore.get().renamePlaylist(data.playlist, n));
                    break;
                case 5:
                    Sheets.confirm(requireContext(), "Xoá playlist?", "\"" + data.playlist.name + "\" sẽ bị xoá vĩnh viễn.",
                            "Xoá", () -> {
                                LibraryStore.get().deletePlaylist(data.playlist);
                                requireActivity().getOnBackPressedDispatcher().onBackPressed();
                            });
                    break;
            }
            return true;
        });
        pm.show();
    }

    private void pickSongs() {
        if (data.playlist == null) return;
        List<Song> all = MusicRepository.get().songs();
        String[] names = new String[all.size()];
        boolean[] checked = new boolean[all.size()];
        for (int i = 0; i < all.size(); i++) {
            names[i] = all.get(i).title + " — " + all.get(i).artist;
            checked[i] = data.playlist.songIds.contains(all.get(i).id);
        }
        Sheets.dress(new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Thêm vào " + data.playlist.name)
                .setMultiChoiceItems(names, checked, (d, w, c) -> checked[w] = c)
                .setNegativeButton("Huỷ", null)
                .setPositiveButton("Xong", (d, w) -> {
                    List<Long> ids = new ArrayList<>(data.playlist.songIds);
                    for (int i = 0; i < all.size(); i++) {
                        long id = all.get(i).id;
                        if (checked[i] && !ids.contains(id)) ids.add(id);
                        if (!checked[i]) ids.remove(id);
                    }
                    data.playlist.songIds.clear();
                    data.playlist.songIds.addAll(ids);
                    LibraryStore.get().addAllToPlaylist(data.playlist, new ArrayList<>());
                })
                .show());
    }

    /** Drag to reorder and swipe to remove for user playlists. */
    private void enableEditing() {
        ItemTouchHelper helper = new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(
                ItemTouchHelper.UP | ItemTouchHelper.DOWN, ItemTouchHelper.START) {
            @Override
            public int getMovementFlags(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder vh) {
                if (vh.getBindingAdapter() != adapter) return 0;
                return super.getMovementFlags(rv, vh);
            }

            @Override
            public boolean onMove(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder from, @NonNull RecyclerView.ViewHolder to) {
                if (to.getBindingAdapter() != adapter) return false;
                int f = from.getBindingAdapterPosition(), t = to.getBindingAdapterPosition();
                adapter.move(f, t);
                LibraryStore.get().movePlaylistItem(data.playlist, f, t);
                return true;
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder vh, int dir) {
                int p = vh.getBindingAdapterPosition();
                Song s = adapter.items().get(p);
                adapter.removeAt(p);
                LibraryStore.get().removeFromPlaylist(data.playlist, s.id);
                com.google.android.material.snackbar.Snackbar.make(list, "Đã xoá \"" + s.title + "\"", 3500)
                        .setAction("Hoàn tác", v -> {
                            data.playlist.songIds.add(Math.min(p, data.playlist.songIds.size()), s.id);
                            LibraryStore.get().addAllToPlaylist(data.playlist, new ArrayList<>());
                        }).show();
            }

            @Override
            public boolean isLongPressDragEnabled() {
                return false;
            }
        });
        adapter.setDragHelper(helper);
        helper.attachToRecyclerView(list);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        View art = header.findViewById(R.id.art);
        art.setScaleX(0.8f);
        art.setScaleY(0.8f);
        art.setAlpha(0f);
        art.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(520).setStartDelay(80)
                .setInterpolator(new DecelerateInterpolator(2f)).start();
    }
}
