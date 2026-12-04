package com.example.mp3.ui;

import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.widget.NestedScrollView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.mp3.MainActivity;
import com.example.mp3.R;
import com.example.mp3.data.LibraryStore;
import com.example.mp3.data.Online;
import com.example.mp3.model.Song;
import com.example.mp3.player.PlaybackManager;
import com.example.mp3.ui.adapter.SongAdapter;
import com.example.mp3.util.Fonts;
import com.example.mp3.util.Ui;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

import java.util.ArrayList;
import java.util.List;

/**
 * "Sóng": music from outside the cabinet. Live radio stations from the Radio Browser directory on
 * the band selector, this week's chart of independent artists on Audius, and search over both.
 * Nothing is fetched until the tab is first opened.
 */
public class OnlineFragment extends BaseFragment implements MainActivity.Scrollable {

    private static final int FIRST_ROWS = 8;

    private EditText query;
    private LinearLayout container;
    private NestedScrollView scroll;
    private View clear, signalDot;
    private TextView signalText;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable searchLater = this::runSearch;
    private int likedSig = -1;
    /** Re-draws only when the saved stations / liked online songs change, not on every play. */
    private final Runnable storeListener = () -> {
        int sig = likedSignature();
        if (sig == likedSig) return;
        likedSig = sig;
        if (isVisible() && !searching()) render();
    };

    private static int likedSignature() {
        return LibraryStore.get().likedOnline(true).hashCode() * 31 + LibraryStore.get().likedOnline(false).hashCode();
    }

    private boolean started;
    /** Selected band; {@code Online.BANDS.length} means "stations you saved". */
    private int band = 0, genre = 0;
    private List<Song> stations, tracks, foundStations, foundTracks;
    private String stationsError, tracksError, searchError;
    private boolean loadingStations, loadingTracks, loadingSearch;
    private boolean allStations, allTracks;
    private String searchedFor = "";
    private int seq;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inf, @Nullable ViewGroup parent, @Nullable Bundle b) {
        View v = inf.inflate(R.layout.fragment_online, parent, false);
        query = v.findViewById(R.id.query);
        container = v.findViewById(R.id.container);
        scroll = v.findViewById(R.id.scroll);
        clear = v.findViewById(R.id.clear);
        signalDot = v.findViewById(R.id.signal_dot);
        signalText = v.findViewById(R.id.signal_text);
        Ui.padTop(v.findViewById(R.id.top));
        query.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int st, int c, int a) {
            }

            @Override
            public void onTextChanged(CharSequence s, int st, int b, int c) {
                clear.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
                h.removeCallbacks(searchLater);
                // searching costs a request: wait until typing pauses
                h.postDelayed(searchLater, s.length() == 0 ? 0 : 700);
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        query.setOnEditorActionListener((tv, id, e) -> {
            if (id == EditorInfo.IME_ACTION_SEARCH) {
                h.removeCallbacks(searchLater);
                runSearch();
                hideKeyboard();
                return true;
            }
            return false;
        });
        clear.setOnClickListener(x -> query.setText(""));
        v.findViewById(R.id.signal).setOnClickListener(x -> refresh());
        LibraryStore.get().addListener(storeListener);
        likedSig = likedSignature();
        return v;
    }

    @Override
    public void onResume() {
        super.onResume();
        // the tab is created hidden with the others: only go on air once it is really shown
        if (!isHidden() && !started) start();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        LibraryStore.get().removeListener(storeListener);
        h.removeCallbacksAndMessages(null);
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        if (query == null) return;
        if (hidden) {
            hideKeyboard();
            return;
        }
        if (!started) start();
        else {
            bindSignal();
            render();
        }
    }

    @Override
    public void scrollToTop() {
        scroll.smoothScrollTo(0, 0);
    }

    /** Opened from the Search tab: look the same words up on the internet. */
    public void search(String q) {
        if (query == null) return;
        query.setText(q);
        query.setSelection(q.length());
        h.removeCallbacks(searchLater);
        if (!started) start();
        runSearch();
    }

    private void start() {
        started = true;
        bindSignal();
        if (Online.connected(requireContext())) {
            loadStations();
            loadTracks();
        }
        render();
    }

    private void refresh() {
        stations = null;
        tracks = null;
        bindSignal();
        if (searching()) runSearch();
        else start();
    }

    private void bindSignal() {
        boolean on = Online.connected(requireContext());
        signalDot.setBackgroundResource(on ? R.drawable.dot_amber : R.drawable.dot_paper);
        signalDot.setAlpha(on ? 1f : 0.5f);
        signalText.setText(on ? "Có sóng" : "Mất sóng · chạm để dò lại");
    }

    private boolean searching() {
        return query != null && query.getText().toString().trim().length() > 0;
    }

    private void hideKeyboard() {
        if (query == null || getContext() == null) return;
        InputMethodManager imm = (InputMethodManager) requireContext().getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
        imm.hideSoftInputFromWindow(query.getWindowToken(), 0);
        query.clearFocus();
    }

    // ------------------------------------------------------------------ loading

    private void loadStations() {
        if (band >= Online.BANDS.length) return; // saved stations are on the device
        loadingStations = true;
        stationsError = null;
        final int want = band;
        Online.stations(Online.BANDS[band], (list, err) -> {
            if (!isAdded() || want != band) return;
            loadingStations = false;
            stations = list;
            stationsError = err;
            if (!searching()) render();
        });
    }

    private void loadTracks() {
        loadingTracks = true;
        tracksError = null;
        final int want = genre;
        Online.trending(Online.GENRES[genre], (list, err) -> {
            if (!isAdded() || want != genre) return;
            loadingTracks = false;
            tracks = list;
            tracksError = err;
            if (!searching()) render();
        });
    }

    private void runSearch() {
        if (container == null) return;
        String q = query.getText().toString().trim();
        if (q.isEmpty()) {
            searchedFor = "";
            render();
            return;
        }
        if (q.equals(searchedFor) && !loadingSearch && searchError == null) {
            render();
            return;
        }
        LibraryStore.get().addSearch(q);
        searchedFor = q;
        foundStations = null;
        foundTracks = null;
        searchError = null;
        loadingSearch = true;
        final int my = ++seq;
        final int[] left = {2};
        Online.Callback<List<Song>> done = (list, err) -> {
            if (!isAdded() || my != seq) return;
            if (err != null) searchError = err;
            if (--left[0] == 0) loadingSearch = false;
            render();
        };
        Online.searchStations(q, (list, err) -> {
            if (my == seq) foundStations = list;
            done.done(list, err);
        });
        Online.searchTracks(q, (list, err) -> {
            if (my == seq) foundTracks = list;
            done.done(list, err);
        });
        render();
    }

    // ------------------------------------------------------------------ rendering

    private void render() {
        if (container == null || getContext() == null) return;
        container.removeAllViews();
        if (!Online.connected(requireContext())) {
            notice(container, R.drawable.ic_wave, "Chưa bắt được sóng",
                    "Bật Wi-Fi hoặc dữ liệu di động để nghe đài và nhạc trực tuyến. Nhạc trong Tủ đĩa vẫn nghe bình thường.",
                    "Dò lại", this::refresh);
            return;
        }
        if (searching()) results();
        else browse();
    }

    private void browse() {
        // --- live radio
        labelRule(container, "Đài phát thanh", "Radio Browser");
        List<String> names = new ArrayList<>();
        for (Online.Band b : Online.BANDS) names.add(b.name);
        List<Song> saved = LibraryStore.get().likedOnline(true);
        if (!saved.isEmpty()) names.add("Đã lưu (" + saved.size() + ")");
        if (band >= names.size()) band = 0;
        chipRow(names, band, i -> {
            if (i == band) return;
            band = i;
            allStations = false;
            stations = null;
            if (band < Online.BANDS.length) loadStations();
            render();
        });
        if (band >= Online.BANDS.length) {
            songList(saved, "Đài đã lưu", allStations, () -> {
                allStations = !allStations;
                render();
            });
        } else if (loadingStations && stations == null) {
            status("Đang dò các đài trên băng " + Online.BANDS[band].name + "…", null);
        } else if (stationsError != null && stations == null) {
            status(stationsError, this::loadStationsAndRender);
        } else if (stations != null && stations.isEmpty()) {
            status("Băng này chưa có đài nào đang phát.", null);
        } else if (stations != null) {
            songList(stations, "Đài · " + Online.BANDS[band].name, allStations, () -> {
                allStations = !allStations;
                render();
            });
        }

        // --- chart of independent artists
        View title = sectionTitle(container, "Audius · nghệ sĩ độc lập", "Bảng xếp hạng tuần",
                tracks != null && !tracks.isEmpty() ? "Phát tất cả" : null,
                () -> PlaybackManager.get().playQueue(tracks, 0, "Bảng xếp hạng Audius"));
        title.setContentDescription("Bảng xếp hạng tuần trên Audius");
        chipRow(java.util.Arrays.asList(Online.GENRE_NAMES), genre, i -> {
            if (i == genre) return;
            genre = i;
            allTracks = false;
            tracks = null;
            loadTracks();
            render();
        });
        if (loadingTracks && tracks == null) {
            status("Đang lấy bảng xếp hạng…", null);
        } else if (tracksError != null && tracks == null) {
            status(tracksError, this::loadTracksAndRender);
        } else if (tracks != null && tracks.isEmpty()) {
            status("Tuần này chưa có bài nào ở thể loại này.", null);
        } else if (tracks != null) {
            songList(tracks, "Bảng xếp hạng Audius", allTracks, () -> {
                allTracks = !allTracks;
                render();
            });
        }

        List<Song> liked = LibraryStore.get().likedOnline(false);
        if (!liked.isEmpty()) {
            sectionTitle(container, null, "Bài trực tuyến đã thích", "Phát tất cả",
                    () -> PlaybackManager.get().playQueue(liked, 0, "Bài trực tuyến đã thích"));
            songList(liked, "Bài trực tuyến đã thích", true, null);
        }
        credits();
    }

    private void results() {
        String q = searchedFor;
        boolean none = (foundStations == null || foundStations.isEmpty()) && (foundTracks == null || foundTracks.isEmpty());
        if (loadingSearch && none) {
            status("Đang dò \"" + q + "\" trên sóng…", null);
            return;
        }
        if (none) {
            if (searchError != null) status(searchError, this::runSearchAgain);
            else notice(container, R.drawable.ic_search, "Không bắt được \"" + q + "\"",
                    "Audius là nơi nghệ sĩ độc lập tự phát hành, nên nhiều bài nổi tiếng không có ở đây. Thử tên đài, thể loại (lofi, jazz…) hoặc nghệ sĩ khác.",
                    null, null);
            return;
        }
        if (foundTracks != null && !foundTracks.isEmpty()) {
            sectionTitle(container, "Audius", "Bài hát (" + foundTracks.size() + ")", "Phát tất cả",
                    () -> PlaybackManager.get().playQueue(foundTracks, 0, "Sóng: " + q));
            songList(foundTracks, "Sóng: " + q, true, null);
        }
        if (foundStations != null && !foundStations.isEmpty()) {
            sectionTitle(container, "Radio Browser", "Đài phát thanh (" + foundStations.size() + ")", null, null);
            songList(foundStations, "Đài: " + q, true, null);
        }
        if (loadingSearch) status("Đang dò thêm…", null);
    }

    private void runSearchAgain() {
        searchedFor = "";
        runSearch();
    }

    private void loadStationsAndRender() {
        loadStations();
        render();
    }

    private void loadTracksAndRender() {
        loadTracks();
        render();
    }

    // ------------------------------------------------------------------ pieces

    private interface IntCallback {
        void on(int i);
    }

    /** Band / genre selector: brass-rimmed chips, the chosen one lit amber. */
    private void chipRow(List<String> names, int selected, IntCallback cb) {
        ChipGroup g = new ChipGroup(requireContext());
        g.setSingleLine(true);
        g.setSingleSelection(true);
        g.setChipSpacingHorizontal(Ui.dp(requireContext(), 8));
        g.setPadding(Ui.dp(requireContext(), 20), 0, Ui.dp(requireContext(), 20), Ui.dp(requireContext(), 4));
        int accent = Ui.accent(requireContext());
        for (int i = 0; i < names.size(); i++) {
            final int k = i;
            Chip c = new Chip(requireContext());
            c.setText(names.get(i));
            c.setCheckable(true);
            c.setCheckedIconVisible(false);
            c.setChecked(i == selected);
            c.setChipBackgroundColor(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                    new int[]{accent, 0x00000000}));
            c.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                    new int[]{0xFF241C15, 0xFFF6EAD0}));
            c.setChipStrokeColor(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                    new int[]{accent, 0xBFC9A45C}));
            c.setChipStrokeWidth(Ui.dp(requireContext(), 1.5f));
            c.setChipCornerRadius(Ui.dp(requireContext(), 6));
            c.setTypeface(Fonts.label(requireContext(), false));
            c.setOnClickListener(v -> {
                Ui.haptic(v);
                cb.on(k);
            });
            g.addView(c);
        }
        HorizontalScrollView hs = new HorizontalScrollView(requireContext());
        hs.setHorizontalScrollBarEnabled(false);
        hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hs.addView(g);
        container.addView(hs);
        if (selected > 2) {
            hs.post(() -> {
                View chip = g.getChildAt(selected);
                if (chip != null) hs.scrollTo(Math.max(0, chip.getLeft() - Ui.dp(requireContext(), 40)), 0);
            });
        }
    }

    /** A list of songs or stations; tapping one plays the whole list from there. */
    private void songList(List<Song> songs, String sourceName, boolean all, Runnable toggleAll) {
        List<Song> shown = all || songs.size() <= FIRST_ROWS + 2 ? songs : songs.subList(0, FIRST_ROWS);
        RecyclerView rv = new RecyclerView(requireContext());
        rv.setLayoutManager(new LinearLayoutManager(requireContext()));
        rv.setNestedScrollingEnabled(false);
        rv.setItemAnimator(null);
        SongAdapter a = new SongAdapter(new SongAdapter.Callbacks() {
            @Override
            public void onSongClick(int position, Song song) {
                hideKeyboard();
                PlaybackManager.get().playQueue(songs, songs.indexOf(song), sourceName);
                if (song.live) Sheets.toast(requireContext(), "Đang dò đài " + song.title + "…");
            }

            @Override
            public void onSongMore(int position, Song song) {
                main().showOptions(song);
            }
        }).subtitle(SongAdapter.SUB_ARTIST_DURATION);
        a.setItems(shown);
        rv.setAdapter(a);
        container.addView(rv);
        if (toggleAll != null && songs.size() > FIRST_ROWS + 2) {
            TextView more = new TextView(requireContext());
            more.setTextAppearance(R.style.Text_Caption);
            more.setTextColor(0xFFF6EAD0);
            more.setGravity(Gravity.CENTER);
            more.setMinHeight(Ui.dp(requireContext(), 44));
            more.setBackgroundResource(R.drawable.bg_brass_outline);
            more.setText(all ? "Thu gọn" : "Hiện thêm " + (songs.size() - FIRST_ROWS));
            more.setOnClickListener(v -> toggleAll.run());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(Ui.dp(requireContext(), 20), Ui.dp(requireContext(), 6), Ui.dp(requireContext(), 20), 0);
            container.addView(more, lp);
        }
    }

    /** One line of status text, optionally with a "try again" link. */
    private void status(String text, Runnable retry) {
        LinearLayout row = new LinearLayout(requireContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(requireContext(), 20), Ui.dp(requireContext(), 12), Ui.dp(requireContext(), 20),
                Ui.dp(requireContext(), 12));
        View dot = new View(requireContext());
        dot.setBackgroundResource(retry == null ? R.drawable.dot_amber : R.drawable.dot_paper);
        row.addView(dot, new LinearLayout.LayoutParams(Ui.dp(requireContext(), 8), Ui.dp(requireContext(), 8)));
        if (retry == null) {
            dot.setAlpha(0.3f);
            dot.animate().alpha(1f).setDuration(700).withEndAction(() -> dot.animate().alpha(0.3f).setDuration(700).start()).start();
        }
        TextView t = new TextView(requireContext());
        t.setTextAppearance(R.style.Text_Sub);
        t.setText(text);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        lp.setMarginStart(Ui.dp(requireContext(), 10));
        row.addView(t, lp);
        if (retry != null) {
            TextView b = new TextView(requireContext());
            b.setTextAppearance(R.style.Text_Caption);
            b.setTextColor(0xFFF6EAD0);
            b.setText("Thử lại");
            b.setGravity(Gravity.CENTER);
            b.setMinHeight(Ui.dp(requireContext(), 40));
            b.setPadding(Ui.dp(requireContext(), 12), 0, Ui.dp(requireContext(), 12), 0);
            b.setBackgroundResource(R.drawable.bg_brass_outline);
            b.setOnClickListener(v -> retry.run());
            row.addView(b);
        }
        container.addView(row);
    }

    private void credits() {
        labelRule(container, "Nguồn sóng", null);
        TextView t = new TextView(requireContext());
        t.setTextAppearance(R.style.Text_Sub);
        t.setText("Đài phát thanh lấy từ danh bạ cộng đồng Radio Browser. Bài hát trên Audius do nghệ sĩ độc lập "
                + "tự phát hành và cho phép phát qua API công khai. Lời bài hát tự động lấy từ thư viện mở LRCLIB. "
                + "Bài nào nghệ sĩ cho tải, bạn có thể tải về Tủ đĩa từ menu của bài.");
        t.setPadding(Ui.dp(requireContext(), 20), 0, Ui.dp(requireContext(), 20), 0);
        t.setLineSpacing(0, 1.15f);
        container.addView(t);
    }
}
