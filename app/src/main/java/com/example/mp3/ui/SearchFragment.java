package com.example.mp3.ui;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognizerIntent;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.widget.NestedScrollView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.mp3.MainActivity;
import com.example.mp3.R;
import com.example.mp3.data.LibraryStore;
import com.example.mp3.data.MusicRepository;
import com.example.mp3.data.Sources;
import com.example.mp3.model.Group;
import com.example.mp3.model.Song;
import com.example.mp3.player.PlaybackManager;
import com.example.mp3.ui.adapter.SongAdapter;
import com.example.mp3.ui.adapter.TileAdapter;
import com.example.mp3.util.Ui;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

import java.util.ArrayList;
import java.util.List;

public class SearchFragment extends BaseFragment implements MainActivity.Scrollable {

    private EditText query;
    private LinearLayout container;
    private NestedScrollView scroll;
    private View clear;
    private TextView scope;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable run = this::render;
    private final Runnable repoListener = this::render;
    private ActivityResultLauncher<Intent> voice;

    @Override
    public void onCreate(@Nullable Bundle b) {
        super.onCreate(b);
        voice = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), r -> {
            if (r.getData() == null) return;
            ArrayList<String> res = r.getData().getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (res != null && !res.isEmpty()) {
                query.setText(res.get(0));
                query.setSelection(query.length());
                LibraryStore.get().addSearch(res.get(0));
            }
        });
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inf, @Nullable ViewGroup parent, @Nullable Bundle b) {
        View v = inf.inflate(R.layout.fragment_search, parent, false);
        query = v.findViewById(R.id.query);
        container = v.findViewById(R.id.container);
        scroll = v.findViewById(R.id.scroll);
        clear = v.findViewById(R.id.clear);
        Ui.padTop(v.findViewById(R.id.top));
        query.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int st, int c, int a) {
            }

            @Override
            public void onTextChanged(CharSequence s, int st, int b, int c) {
                clear.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
                h.removeCallbacks(run);
                h.postDelayed(run, 180);
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        query.setOnEditorActionListener((tv, id, e) -> {
            if (id == EditorInfo.IME_ACTION_SEARCH) {
                LibraryStore.get().addSearch(query.getText().toString());
                hideKeyboard();
                return true;
            }
            return false;
        });
        clear.setOnClickListener(x -> query.setText(""));
        scope = v.findViewById(R.id.scope);
        v.findViewById(R.id.mic).setOnClickListener(x -> startVoice());
        MusicRepository.get().addListener(repoListener);
        render();
        return v;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        MusicRepository.get().removeListener(repoListener);
        h.removeCallbacksAndMessages(null);
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        if (query == null) return;
        if (hidden) hideKeyboard();
        else if (query.length() == 0) render();
    }

    @Override
    public void scrollToTop() {
        scroll.smoothScrollTo(0, 0);
        query.requestFocus();
        InputMethodManager imm = (InputMethodManager) requireContext().getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
        imm.showSoftInput(query, 0);
    }

    private void hideKeyboard() {
        if (query == null || getContext() == null) return;
        InputMethodManager imm = (InputMethodManager) requireContext().getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
        imm.hideSoftInputFromWindow(query.getWindowToken(), 0);
        query.clearFocus();
    }

    private void startVoice() {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
                .putExtra(RecognizerIntent.EXTRA_PROMPT, "Bạn muốn nghe gì?");
        try {
            voice.launch(i);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(requireContext(), "Thiết bị không hỗ trợ nhận giọng nói", Toast.LENGTH_SHORT).show();
        }
    }

    private void render() {
        if (container == null) return;
        container.removeAllViews();
        String q = query.getText().toString().trim();
        if (q.isEmpty()) browse();
        else results(q);
    }

    // ------------------------------------------------------------------ browse

    private void browse() {
        MusicRepository repo = MusicRepository.get();
        if (scope != null) scope.setText("trong " + repo.songs().size() + " bài, " + repo.albums().size() + " album");
        List<String> recent = LibraryStore.get().recentSearches();
        if (!recent.isEmpty()) {
            View rule = labelRule(container, "Tìm gần đây", "Xoá");
            TextView clearAll = rule.findViewById(R.id.right);
            clearAll.setOnClickListener(v -> {
                LibraryStore.get().clearSearches();
                render();
            });
            clearAll.setMinHeight(Ui.dp(requireContext(), 32));
            ChipGroup g = new ChipGroup(requireContext());
            g.setPadding(Ui.dp(requireContext(), 20), 0, Ui.dp(requireContext(), 20), 0);
            for (String s : recent) {
                Chip c = new Chip(requireContext());
                c.setText(s);
                c.setChipIconResource(R.drawable.ic_history);
                c.setChipIconSize(Ui.dp(requireContext(), 16));
                c.setChipIconTint(android.content.res.ColorStateList.valueOf(0xFFD8C49E));
                c.setChipBackgroundColor(android.content.res.ColorStateList.valueOf(0x00000000));
                c.setChipStrokeColor(android.content.res.ColorStateList.valueOf(0xBFC9A45C));
                c.setChipStrokeWidth(Ui.dp(requireContext(), 1.5f));
                c.setChipCornerRadius(Ui.dp(requireContext(), 6));
                c.setTextColor(0xFFF6EAD0);
                c.setTypeface(com.example.mp3.util.Fonts.body(requireContext(), false));
                c.setOnClickListener(v -> {
                    query.setText(s);
                    query.setSelection(s.length());
                });
                g.addView(c);
            }
            container.addView(g);
        }
        labelRule(container, "Duyệt tìm", null);
        GridLayout grid = new GridLayout(requireContext());
        grid.setColumnCount(2);
        grid.setPadding(Ui.dp(requireContext(), 14), 0, Ui.dp(requireContext(), 14), 0);
        int[] n = {1};
        addBrowse(grid, "Nghe nhiều nhất", Sources.MOST, "", n);
        addBrowse(grid, "Mới thêm gần đây", Sources.NEW, "", n);
        addBrowse(grid, "Viên ngọc lãng quên", Sources.FORGOTTEN, "", n);
        addBrowse(grid, "Bài hát đã thích", Sources.FAVORITES, "", n);
        addBrowse(grid, "Dưới 3 phút", Sources.SHORT, "", n);
        addBrowse(grid, "Trên 5 phút", Sources.LONG, "", n);
        addBrowse(grid, "Ngày này năm xưa", Sources.TIME_MACHINE, "", n);
        for (int d : Sources.decades()) addBrowse(grid, "Thập niên " + d, Sources.DECADE, String.valueOf(d), n);
        container.addView(grid);

        List<Group> folders = repo.folders();
        if (!folders.isEmpty()) {
            labelRule(container, "Thư mục trên máy", folders.size() + " thư mục");
            GridLayout fg = new GridLayout(requireContext());
            fg.setColumnCount(3);
            fg.setPadding(Ui.dp(requireContext(), 14), 0, Ui.dp(requireContext(), 14), 0);
            for (int i = 0; i < Math.min(9, folders.size()); i++) {
                Group f = folders.get(i);
                TextView t = new TextView(requireContext());
                t.setText(f.title);
                t.setMaxLines(1);
                t.setEllipsize(android.text.TextUtils.TruncateAt.END);
                t.setGravity(android.view.Gravity.CENTER);
                t.setTextSize(12);
                t.setTextColor(0xFF2B1D14);
                t.setTypeface(com.example.mp3.util.Fonts.label(requireContext(), false));
                t.setBackgroundResource(R.drawable.bg_tab_holder);
                t.setSelected(true);
                t.setPadding(Ui.dp(requireContext(), 8), 0, Ui.dp(requireContext(), 8), 0);
                android.graphics.drawable.Drawable icon = requireContext().getDrawable(R.drawable.ic_folder);
                if (icon != null) {
                    icon = icon.mutate();
                    icon.setTint(0xFF2B1D14);
                    int sz = Ui.dp(requireContext(), 14);
                    icon.setBounds(0, 0, sz, sz);
                    t.setCompoundDrawables(icon, null, null, null);
                    t.setCompoundDrawablePadding(Ui.dp(requireContext(), 5));
                }
                t.setContentDescription("Thư mục " + f.title);
                t.setOnClickListener(x -> main().openSource(Sources.FOLDER, f.key));
                GridLayout.LayoutParams lp = new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED),
                        GridLayout.spec(GridLayout.UNDEFINED, 1f));
                lp.width = 0;
                lp.height = Ui.dp(requireContext(), 46);
                int m = Ui.dp(requireContext(), 3);
                lp.setMargins(m, m, m, m);
                fg.addView(t, lp);
            }
            container.addView(fg);
        }
    }

    private void addBrowse(GridLayout grid, String title, int type, String key, int[] number) {
        Sources.Result r = Sources.resolve(type, key);
        if (r.songs.isEmpty() && type != Sources.FAVORITES) return;
        View v = LayoutInflater.from(requireContext()).inflate(R.layout.item_browse, grid, false);
        ((TextView) v.findViewById(R.id.title)).setText(title);
        ((TextView) v.findViewById(R.id.number)).setText("N°" + number[0]++);
        ((TextView) v.findViewById(R.id.count)).setText(r.songs.size() + " bài");
        v.setContentDescription(title + ", " + r.songs.size() + " bài");
        v.setOnClickListener(x -> main().openSource(type, key));
        Ui.pressable(v);
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED),
                GridLayout.spec(GridLayout.UNDEFINED, 1f));
        lp.width = 0;
        lp.height = Ui.dp(requireContext(), 84);
        int m = Ui.dp(requireContext(), 5);
        lp.setMargins(m, m, m, m);
        grid.addView(v, lp);
    }

    // ------------------------------------------------------------------ results

    private void results(String q) {
        MusicRepository repo = MusicRepository.get();
        List<Song> songs = repo.searchSongs(q);
        List<Group> artists = repo.searchGroups(repo.artists(), q);
        List<Group> albums = repo.searchGroups(repo.albums(), q);
        if (songs.isEmpty() && artists.isEmpty() && albums.isEmpty()) {
            notice(container, R.drawable.ic_search, "Tủ đĩa không có \"" + q + "\"",
                    "Thử từ khoá khác, hoặc dò bài này trên sóng trực tuyến (Audius và đài phát thanh).",
                    "Tìm trên Sóng", () -> main().openOnline(q));
            return;
        }
        if (!artists.isEmpty()) {
            sectionTitle(container, null, "Nghệ sĩ", null, null);
            tileRow(container, TileAdapter.ARTIST, artistTiles(artists, 15));
        }
        if (!albums.isEmpty()) {
            sectionTitle(container, null, "Album", null, null);
            tileRow(container, TileAdapter.CARD, albumTiles(albums, 15));
        }
        if (!songs.isEmpty()) {
            sectionTitle(container, null, "Bài hát (" + songs.size() + ")", "Phát tất cả", () -> {
                LibraryStore.get().addSearch(q);
                PlaybackManager.get().playQueue(songs, 0, "Tìm kiếm: " + q);
            });
            List<Song> shown = songs.subList(0, Math.min(80, songs.size()));
            RecyclerView rv = new RecyclerView(requireContext());
            rv.setLayoutManager(new LinearLayoutManager(requireContext()));
            rv.setNestedScrollingEnabled(false);
            SongAdapter a = new SongAdapter(new SongAdapter.Callbacks() {
                @Override
                public void onSongClick(int position, Song song) {
                    LibraryStore.get().addSearch(q);
                    hideKeyboard();
                    PlaybackManager.get().playQueue(shown, position, "Tìm kiếm: " + q);
                }

                @Override
                public void onSongMore(int position, Song song) {
                    main().showOptions(song);
                }
            }).subtitle(SongAdapter.SUB_ARTIST_ALBUM);
            a.setItems(shown);
            rv.setAdapter(a);
            container.addView(rv);
        }
        onlineLink(q);
    }

    /** "Not here? Look for it on the air." */
    private void onlineLink(String q) {
        TextView t = new TextView(requireContext());
        t.setTextAppearance(R.style.Text_Title);
        t.setText("Dò \"" + q + "\" trên Sóng trực tuyến  →");
        t.setGravity(android.view.Gravity.CENTER);
        t.setMinHeight(Ui.dp(requireContext(), 52));
        t.setBackgroundResource(R.drawable.bg_brass_outline);
        t.setPadding(Ui.dp(requireContext(), 14), 0, Ui.dp(requireContext(), 14), 0);
        t.setOnClickListener(v -> {
            hideKeyboard();
            main().openOnline(q);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Ui.dp(requireContext(), 20), Ui.dp(requireContext(), 22), Ui.dp(requireContext(), 20), 0);
        container.addView(t, lp);
    }
}
