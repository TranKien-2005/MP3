package com.example.mp3.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.widget.NestedScrollView;

import com.example.mp3.MainActivity;
import com.example.mp3.R;
import com.example.mp3.data.LibraryStore;
import com.example.mp3.data.MusicRepository;
import com.example.mp3.data.Sources;
import com.example.mp3.model.Group;
import com.example.mp3.model.Song;
import com.example.mp3.player.PlaybackManager;
import com.example.mp3.ui.adapter.Tile;
import com.example.mp3.ui.adapter.TileAdapter;
import com.example.mp3.ui.view.HourStripView;
import com.example.mp3.ui.view.MiniVinylView;
import com.example.mp3.ui.view.TunerDialView;
import com.example.mp3.util.ArtLoader;
import com.example.mp3.util.ColorUtil;
import com.example.mp3.util.Ui;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class HomeFragment extends BaseFragment implements MainActivity.Scrollable {

    private LinearLayout container;
    private NestedScrollView scroll;
    private boolean dirty = true;
    private final Runnable repoListener = this::rebuild;
    private final Runnable storeListener = () -> dirty = true;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inf, @Nullable ViewGroup parent, @Nullable Bundle b) {
        View v = inf.inflate(R.layout.fragment_scroll, parent, false);
        container = v.findViewById(R.id.container);
        scroll = v.findViewById(R.id.scroll);
        return v;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        MusicRepository.get().addListener(repoListener);
        LibraryStore.get().addListener(storeListener);
        rebuild();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        MusicRepository.get().removeListener(repoListener);
        LibraryStore.get().removeListener(storeListener);
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        if (!hidden && dirty) rebuild();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (dirty && !isHidden()) rebuild();
    }

    @Override
    public void scrollToTop() {
        scroll.smoothScrollTo(0, 0);
    }

    private void rebuild() {
        if (container == null) return;
        dirty = false;
        container.removeAllViews();
        header();
        MusicRepository repo = MusicRepository.get();
        if (!MusicRepository.hasPermission(requireContext())) {
            notice(container, R.drawable.ic_headphones, "Cho phép truy cập nhạc",
                    "Aurora cần quyền đọc tệp âm thanh để hiển thị thư viện nhạc trên máy của bạn.",
                    "Cho phép", () -> main().requestMusicPermission());
        } else if (repo.isLoaded() && repo.isUsingDemo() && !LibraryStore.get().showDemo()) {
            notice(container, R.drawable.ic_sparkle, "Chưa tìm thấy nhạc trên máy",
                    "Đang hiển thị 3 bài demo để bạn trải nghiệm. Tải nhạc lên từ máy, Google Drive hoặc từ đường link nhé!",
                    "Thêm nhạc", () -> Sheets.addMusic(main()));
        }
        if (!repo.isLoaded()) return;
        List<Song> all = repo.songs();
        if (all.isEmpty()) return;

        stations(all);
        program();
        logCard();
        featured();

        List<Song> recent = repo.byIds(LibraryStore.get().history());
        if (!recent.isEmpty()) {
            sectionTitle(container, null, "Nghe gần đây", "Xem tất cả", () -> main().openSource(Sources.RECENT, ""));
            tileRow(container, TileAdapter.CARD, songTiles(recent, "Nghe gần đây", 15));
        }

        List<Sources.Mix> mixes = Sources.dailyMixes();
        if (!mixes.isEmpty()) {
            sectionTitle(container, "Làm mới mỗi ngày", "Mix dành cho bạn", null, null);
            List<Tile> tiles = new ArrayList<>();
            for (int i = 0; i < mixes.size(); i++) {
                final int k = i;
                Sources.Mix m = mixes.get(i);
                Tile t = new Tile(m.title, m.subtitle, m.songs.get(0)).badge(m.title);
                t.click(() -> main().openSource(Sources.MIX, String.valueOf(k)));
                t.play(() -> PlaybackManager.get().playQueue(m.songs, 0, m.title));
                tiles.add(t);
            }
            tileRow(container, TileAdapter.CARD, tiles);
        }

        sectionTitle(container, null, "Mới thêm gần đây", "Xem tất cả", () -> main().openSource(Sources.NEW, ""));
        List<Song> fresh = repo.recentlyAdded(15);
        tileRow(container, TileAdapter.CARD, songTiles(fresh, "Mới thêm gần đây", 15));

        List<Group> albums = new ArrayList<>(repo.albums());
        if (albums.size() > 1) {
            Collections.shuffle(albums, new java.util.Random(Sources.daySeed()));
            sectionTitle(container, null, "Album dành cho bạn", "Thư viện", () -> main().selectTab(2));
            tileRow(container, TileAdapter.CARD, albumTiles(albums, 12));
        }

        List<Group> artists = new ArrayList<>(repo.artists());
        Collections.sort(artists, (x, y) -> Integer.compare(y.songs.size(), x.songs.size()));
        if (!artists.isEmpty()) {
            sectionTitle(container, null, "Nghệ sĩ của bạn", null, null);
            tileRow(container, TileAdapter.ARTIST, artistTiles(artists, 15));
        }

        List<Song> forgotten = Sources.forgotten(12);
        if (forgotten.size() > 3) {
            sectionTitle(container, "Khám phá lại", "Viên ngọc bị lãng quên", "Xem tất cả",
                    () -> main().openSource(Sources.FORGOTTEN, ""));
            tileRow(container, TileAdapter.CARD, songTiles(forgotten, "Viên ngọc bị lãng quên", 12));
        }
        animateIn();
    }

    private View headerView;

    private void header() {
        View h = LayoutInflater.from(requireContext()).inflate(R.layout.view_home_header, container, false);
        headerView = h;
        Ui.padTop(h.findViewById(R.id.header));
        ((TextView) h.findViewById(R.id.greeting)).setText(Ui.greeting());
        Date now = new Date();
        String day = new SimpleDateFormat("EEEE dd.MM", new Locale("vi")).format(now);
        String time = new SimpleDateFormat("HH:mm", Locale.US).format(now);
        ((TextView) h.findViewById(R.id.date)).setText(day + " · " + time);
        ((TextView) h.findViewById(R.id.tagline)).setText(tagline());
        h.findViewById(R.id.settings).setOnClickListener(v -> Sheets.settings(main()));
        h.findViewById(R.id.history).setOnClickListener(v -> main().openSource(Sources.RECENT, ""));
        container.addView(h);
    }

    private String tagline() {
        LibraryStore st = LibraryStore.get();
        int h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        long today = st.daySeconds(LibraryStore.dayKey(new Date()));
        int streak = st.streak();
        if (streak >= 2) return "Chuỗi " + streak + " ngày nghe nhạc liên tiếp. Dò một đài để giữ chuỗi nhé.";
        if (today > 600) return "Hôm nay bạn đã nghe " + Ui.longDuration(today * 1000) + " nhạc.";
        if (h < 5 || h >= 22) return "Vặn nhỏ âm lượng, dò một đài thật êm cho đêm muộn.";
        if (h < 11) return "Dò một đài để bắt đầu ngày mới.";
        if (h < 18) return "Một đài nhạc cho buổi chiều tập trung.";
        return "Dò một đài để thư giãn sau một ngày dài.";
    }

    /** A station of the tuning dial: a list of songs the radio can play. */
    private static final class Station {
        final String name;
        final int type;
        final String key;
        final List<Song> songs;

        Station(String name, int type, String key, List<Song> songs) {
            this.name = name;
            this.type = type;
            this.key = key;
            this.songs = songs;
        }
    }

    private void stations(List<Song> all) {
        if (headerView == null) return;
        List<Station> list = new ArrayList<>();
        list.add(new Station("Giờ này", Sources.PROGRAM, "", Sources.resolve(Sources.PROGRAM, "").songs));
        list.add(new Station("Đã thích", Sources.FAVORITES, "", Sources.resolve(Sources.FAVORITES, "").songs));
        List<Sources.Mix> mixes = Sources.dailyMixes();
        if (!mixes.isEmpty()) list.add(new Station(mixes.get(0).title, Sources.MIX, "0", mixes.get(0).songs));
        list.add(new Station("Mới thêm", Sources.NEW, "", Sources.resolve(Sources.NEW, "").songs));
        list.add(new Station("Nghe nhiều", Sources.MOST, "", Sources.resolve(Sources.MOST, "").songs));
        list.add(new Station("Lãng quên", Sources.FORGOTTEN, "", Sources.resolve(Sources.FORGOTTEN, "").songs));
        list.add(new Station("Trộn bài", Sources.ALL, "", all));
        List<String> names = new ArrayList<>();
        for (Station st : list) names.add(st.name);
        int saved = Math.min(LibraryStore.get().prefs().getInt("dialStation", 0), list.size() - 1);

        TunerDialView dial = headerView.findViewById(R.id.dial);
        TextView label = headerView.findViewById(R.id.station);
        View play = headerView.findViewById(R.id.play_station);
        View tube = headerView.findViewById(R.id.tube);
        final int[] cur = {saved};
        Runnable bind = () -> {
            Station st = list.get(cur[0]);
            label.setText("Đài " + st.name + " · " + st.songs.size() + " bài");
            play.setEnabled(!st.songs.isEmpty());
            play.setAlpha(st.songs.isEmpty() ? 0.4f : 1f);
        };
        dial.setStations(names, saved);
        dial.setListener(i -> {
            cur[0] = i;
            LibraryStore.get().prefs().edit().putInt("dialStation", i).apply();
            bind.run();
            tube.setAlpha(0.3f);
            tube.animate().alpha(1f).setDuration(500).start();
        });
        bind.run();
        label.setOnClickListener(v -> {
            Station st = list.get(cur[0]);
            if (st.type == Sources.ALL) main().selectTab(2);
            else main().openSource(st.type, st.key);
        });
        play.setOnClickListener(v -> {
            Station st = list.get(cur[0]);
            if (st.songs.isEmpty()) return;
            Ui.haptic(v);
            if (st.type == Sources.ALL) PlaybackManager.get().shuffleAll(st.songs, "Đài Trộn bài");
            else PlaybackManager.get().playQueue(st.songs, 0, "Đài " + st.name);
        });
    }

    /**
     * "Chương trình giờ này": like a printed radio listing, the programme for this part of the
     * day with the clock time each record would start if you put the needle down now.
     */
    private void program() {
        com.example.mp3.data.Discover.Program pr = com.example.mp3.data.Discover.programNow();
        if (pr.songs.size() < 3) return;
        View card = LayoutInflater.from(requireContext()).inflate(R.layout.view_program, container, false);
        ((TextView) card.findViewById(R.id.program_slot)).setText(pr.slot);
        ((TextView) card.findViewById(R.id.program_title)).setText(pr.title);
        ((TextView) card.findViewById(R.id.program_blurb)).setText(pr.blurb);
        LinearLayout rows = card.findViewById(R.id.program_rows);
        SimpleDateFormat hm = new SimpleDateFormat("HH:mm", Locale.US);
        long at = System.currentTimeMillis();
        String source = pr.title; // same name the programme page plays under
        for (int i = 0; i < Math.min(4, pr.songs.size()); i++) {
            final int k = i;
            Song s = pr.songs.get(i);
            View row = LayoutInflater.from(requireContext()).inflate(R.layout.item_log_row, rows, false);
            ((TextView) row.findViewById(R.id.time)).setText(hm.format(new Date(at)));
            android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(s.title);
            sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, sb.length(), 0);
            int from = sb.length();
            sb.append(" — ").append(s.artist);
            sb.setSpan(new android.text.style.ForegroundColorSpan(0xFF6A5A48), from, sb.length(), 0);
            ((TextView) row.findViewById(R.id.text)).setText(sb);
            TextView tag = row.findViewById(R.id.tag);
            tag.setText(LibraryStore.get().periodSeconds(s.id, pr.period) > 0 ? "Quen" : "Mới");
            tag.setTextColor(LibraryStore.get().periodSeconds(s.id, pr.period) > 0 ? 0xFF6A5A48 : 0xFFB8432F);
            row.setContentDescription(hm.format(new Date(at)) + ", " + s.title + ", " + s.artist);
            row.setOnClickListener(v -> PlaybackManager.get().playQueue(pr.songs, k, source));
            rows.addView(row);
            at += Math.max(60000, s.duration);
        }
        long total = 0;
        for (Song s : pr.songs) total += s.duration;
        TextView all = card.findViewById(R.id.program_all);
        all.setText(pr.songs.size() + " đĩa · " + Ui.longDuration(total));
        all.setOnClickListener(v -> main().openSource(Sources.PROGRAM, ""));
        card.findViewById(R.id.program_play).setOnClickListener(v -> {
            Ui.bounce(v);
            PlaybackManager.get().playQueue(pr.songs, 0, source);
        });
        container.addView(card);
    }

    /** "Sổ nghe": hours of the day you listen, and the last records you played. */
    private void logCard() {
        LibraryStore st = LibraryStore.get();
        MusicRepository repo = MusicRepository.get();
        View card = LayoutInflater.from(requireContext()).inflate(R.layout.view_home_log, container, false);
        long today = st.daySeconds(LibraryStore.dayKey(new Date()));
        ((TextView) card.findViewById(R.id.log_total)).setText(Math.round(today / 60f) + " phút hôm nay");
        HourStripView strip = card.findViewById(R.id.log_hours);
        strip.setData(st.hours(), Ui.accent(requireContext()));
        int peak = strip.peak();
        ((TextView) card.findViewById(R.id.log_golden)).setText(peak < 0
                ? "Nghe vài bài để sổ ghi lại giờ vàng của bạn."
                : String.format(Locale.US, "Giờ vàng %02d:00–%02d:00, lúc bạn nghe nhiều nhất", peak, (peak + 1) % 24));
        LinearLayout rows = card.findViewById(R.id.log_rows);
        List<Song> recent = repo.byIds(st.history());
        Song now = PlaybackManager.get().current();
        String lastDay = null;
        SimpleDateFormat hm = new SimpleDateFormat("HH:mm", Locale.US);
        String todayKey = LibraryStore.dayKey(new Date());
        String yesterdayKey = LibraryStore.dayKey(new Date(System.currentTimeMillis() - 86400000L));
        int shown = 0;
        for (int i = 0; i < recent.size() && shown < 4; i++) {
            final int k = i;
            Song s = recent.get(i);
            long at = st.lastPlayed(s.id);
            if (at <= 0) continue;
            String dk = LibraryStore.dayKey(new Date(at));
            if (!dk.equals(lastDay)) {
                if (lastDay != null || !dk.equals(todayKey)) {
                    TextView day = new TextView(requireContext());
                    day.setTextAppearance(R.style.Text_Ink_Label_Muted);
                    day.setText(dk.equals(todayKey) ? "Hôm nay" : dk.equals(yesterdayKey) ? "Hôm qua"
                            : new SimpleDateFormat("dd.MM.yyyy", Locale.US).format(new Date(at)));
                    day.setPadding(Ui.dp(requireContext(), 72), Ui.dp(requireContext(), 8), 0, Ui.dp(requireContext(), 2));
                    rows.addView(day);
                }
                lastDay = dk;
            }
            View row = LayoutInflater.from(requireContext()).inflate(R.layout.item_log_row, rows, false);
            boolean playing = now != null && now.id == s.id;
            ((TextView) row.findViewById(R.id.time)).setText(hm.format(new Date(at)));
            TextView text = row.findViewById(R.id.text);
            android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(s.title);
            sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, sb.length(), 0);
            int from = sb.length();
            sb.append(" — ").append(s.artist);
            sb.setSpan(new android.text.style.ForegroundColorSpan(0xFF6A5A48), from, sb.length(), 0);
            text.setText(sb);
            TextView tag = row.findViewById(R.id.tag);
            int plays = st.playCount(s.id);
            if (playing) {
                tag.setText("Đang quay");
                tag.setTextColor(0xFFB8432F);
                View dot = row.findViewById(R.id.dot);
                dot.setBackgroundResource(R.drawable.dot_amber);
                dot.getLayoutParams().width = Ui.dp(requireContext(), 13);
                dot.getLayoutParams().height = Ui.dp(requireContext(), 13);
            } else {
                tag.setText(plays > 1 ? "×" + plays : "");
            }
            row.setContentDescription(hm.format(new Date(at)) + ", " + s.title + ", " + s.artist);
            row.setOnClickListener(v -> PlaybackManager.get().playQueue(recent, k, "Sổ nghe"));
            rows.addView(row);
            shown++;
        }
        if (shown == 0) {
            TextView empty = new TextView(requireContext());
            empty.setTextAppearance(R.style.Text_Ink_Muted);
            empty.setText("Sổ còn trống. Bài bạn nghe sẽ được ghi lại ở đây kèm giờ nghe.");
            empty.setPadding(0, Ui.dp(requireContext(), 10), 0, Ui.dp(requireContext(), 6));
            rows.addView(empty);
        }
        container.addView(card);
    }

    private void featured() {
        Song s = Sources.songOfTheDay();
        if (s == null) return;
        View v = LayoutInflater.from(requireContext()).inflate(R.layout.view_featured, container, false);
        ((TextView) v.findViewById(R.id.title)).setText(s.title);
        ((TextView) v.findViewById(R.id.subtitle)).setText(s.artist);
        ImageView art = v.findViewById(R.id.art);
        MiniVinylView vinyl = v.findViewById(R.id.vinyl);
        ArtLoader.load(requireContext(), s, 400, (b, real) -> {
            art.setImageBitmap(b);
            vinyl.setLabelColor(ColorUtil.extract(b)[0]);
        });
        v.findViewById(R.id.play).setOnClickListener(x -> {
            Ui.bounce(x);
            List<Song> q = new ArrayList<>(MusicRepository.get().songs());
            q.remove(s);
            Collections.shuffle(q);
            q.add(0, s);
            PlaybackManager.get().playQueue(q, 0, "Đĩa của ngày");
        });
        v.setOnClickListener(x -> main().showOptions(s));
        container.addView(v);
    }

    private void animateIn() {
        for (int i = 0; i < container.getChildCount(); i++) {
            View c = container.getChildAt(i);
            c.setAlpha(0f);
            c.setTranslationY(Ui.dp(requireContext(), 18));
            c.animate().alpha(1f).translationY(0).setStartDelay(Math.min(i, 10) * 45L).setDuration(420)
                    .setInterpolator(new DecelerateInterpolator(1.6f)).start();
        }
    }
}
