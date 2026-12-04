package com.example.mp3.data;

import com.example.mp3.model.Group;
import com.example.mp3.model.Playlist;
import com.example.mp3.model.Song;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/** Resolves every kind of song collection the UI can open into a title + song list. */
public final class Sources {

    public static final int ALBUM = 1, ARTIST = 2, FOLDER = 3, PLAYLIST = 4, FAVORITES = 5, RECENT = 6,
            MOST = 7, NEW = 8, FORGOTTEN = 9, MIX = 10, SHORT = 11, LONG = 12, DECADE = 13, ALL = 14,
            TIME_MACHINE = 15, PROGRAM = 16, SONG_RADIO = 17;

    public static final class Result {
        public String title;
        public String subtitle;
        public String caption;
        public List<Song> songs = new ArrayList<>();
        public boolean ranked;
        public boolean editable;
        public Playlist playlist;
    }

    private Sources() {
    }

    private static MusicRepository repo() {
        return MusicRepository.get();
    }

    private static LibraryStore store() {
        return LibraryStore.get();
    }

    public static Result resolve(int type, String key) {
        Result r = new Result();
        switch (type) {
            case ALBUM: {
                Group g = repo().find(Group.ALBUM, key);
                r.caption = "Album";
                if (g != null) {
                    r.title = g.title;
                    r.songs.addAll(g.songs);
                    r.subtitle = g.subtitle;
                }
                break;
            }
            case ARTIST: {
                Group g = repo().find(Group.ARTIST, key);
                r.caption = "Nghệ sĩ";
                if (g != null) {
                    r.title = g.title;
                    r.songs.addAll(g.songs);
                    r.subtitle = g.subtitle;
                }
                break;
            }
            case FOLDER: {
                Group g = repo().find(Group.FOLDER, key);
                r.caption = "Thư mục";
                if (g != null) {
                    r.title = g.title;
                    r.songs.addAll(g.songs);
                }
                break;
            }
            case PLAYLIST: {
                Playlist p = store().playlist(Long.parseLong(key));
                r.caption = "Playlist";
                if (p != null) {
                    r.title = p.name;
                    r.playlist = p;
                    r.editable = true;
                    r.songs.addAll(repo().byIds(p.songIds));
                }
                break;
            }
            case FAVORITES:
                r.caption = "Playlist";
                r.title = "Bài hát đã thích";
                // saved radio stations live in the "Sóng" tab, not among songs
                for (Song s : repo().byIds(store().favorites())) if (!s.live) r.songs.add(s);
                break;
            case RECENT:
                r.caption = "Lịch sử";
                r.title = "Nghe gần đây";
                r.songs.addAll(repo().byIds(store().history()));
                break;
            case MOST:
                r.caption = "Bảng xếp hạng của bạn";
                r.title = "Nghe nhiều nhất";
                r.songs.addAll(mostPlayed(50));
                r.ranked = true;
                break;
            case NEW:
                r.caption = "Mới cập nhật";
                r.title = "Mới thêm gần đây";
                r.songs.addAll(repo().recentlyAdded(50));
                break;
            case FORGOTTEN:
                r.caption = "Khám phá lại";
                r.title = "Viên ngọc bị lãng quên";
                r.subtitle = "Những bài bạn ít nghe hoặc chưa nghe bao giờ";
                r.songs.addAll(forgotten(40));
                break;
            case MIX: {
                int idx = Integer.parseInt(key);
                List<Mix> mixes = dailyMixes();
                r.caption = "Mix hằng ngày";
                if (idx < mixes.size()) {
                    r.title = mixes.get(idx).title;
                    r.subtitle = mixes.get(idx).subtitle;
                    r.songs.addAll(mixes.get(idx).songs);
                }
                break;
            }
            case SHORT:
                r.caption = "Duyệt";
                r.title = "Nhanh gọn (< 3 phút)";
                for (Song s : repo().songs()) if (s.duration < 180000) r.songs.add(s);
                break;
            case LONG:
                r.caption = "Duyệt";
                r.title = "Thả trôi (> 5 phút)";
                for (Song s : repo().songs()) if (s.duration > 300000) r.songs.add(s);
                break;
            case DECADE: {
                int d = Integer.parseInt(key);
                r.caption = "Cỗ máy thời gian";
                r.title = "Thập niên " + d;
                for (Song s : repo().songs()) if (s.year >= d && s.year < d + 10) r.songs.add(s);
                break;
            }
            case TIME_MACHINE: {
                r.caption = "Ngày này năm xưa";
                r.title = "Nhạc được thêm tháng này các năm trước";
                Calendar now = Calendar.getInstance();
                Calendar c = Calendar.getInstance();
                for (Song s : repo().songs()) {
                    c.setTimeInMillis(s.dateAdded);
                    if (c.get(Calendar.MONTH) == now.get(Calendar.MONTH)
                            && c.get(Calendar.YEAR) < now.get(Calendar.YEAR)) r.songs.add(s);
                }
                break;
            }
            case PROGRAM: {
                Discover.Program p = Discover.programNow();
                r.caption = "Chương trình giờ này · " + p.slot;
                r.title = p.title;
                r.subtitle = p.blurb;
                r.songs.addAll(p.songs);
                break;
            }
            case SONG_RADIO: {
                Song seed = repo().byId(Long.parseLong(key));
                r.caption = "Đài từ một bài";
                if (seed != null) {
                    r.title = "Đài " + seed.title;
                    r.subtitle = "Bắt đầu từ " + seed.title + ", tiếp theo là những bài hợp không khí";
                    r.songs.add(seed);
                    r.songs.addAll(Discover.similarTo(seed, 40, null));
                }
                break;
            }
            default:
                r.caption = "Thư viện";
                r.title = "Tất cả bài hát";
                r.songs.addAll(repo().songs());
        }
        if (r.title == null) r.title = "Không tìm thấy";
        if (r.subtitle == null) {
            long total = 0;
            for (Song s : r.songs) total += s.duration;
            r.subtitle = r.songs.size() + " bài hát • " + com.example.mp3.util.Ui.longDuration(total);
        }
        return r;
    }

    public static List<Song> mostPlayed(int max) {
        List<Map.Entry<Long, Integer>> e = new ArrayList<>(store().playCounts().entrySet());
        Collections.sort(e, (a, b) -> Integer.compare(b.getValue(), a.getValue()));
        List<Song> out = new ArrayList<>();
        for (Map.Entry<Long, Integer> en : e) {
            Song s = repo().byId(en.getKey());
            if (s != null && en.getValue() > 0) out.add(s);
            if (out.size() >= max) break;
        }
        return out;
    }

    public static List<Song> forgotten(int max) {
        List<Song> l = new ArrayList<>(repo().songs());
        Collections.shuffle(l, new Random(daySeed()));
        Collections.sort(l, (a, b) -> Integer.compare(store().playCount(a.id), store().playCount(b.id)));
        return l.subList(0, Math.min(max, l.size()));
    }

    public static long daySeed() {
        Calendar c = Calendar.getInstance();
        return c.get(Calendar.YEAR) * 1000L + c.get(Calendar.DAY_OF_YEAR);
    }

    /** Deterministic "song of the day". */
    public static Song songOfTheDay() {
        List<Song> all = repo().songs();
        if (all.isEmpty()) return null;
        return all.get(new Random(daySeed() * 7919).nextInt(all.size()));
    }

    public static final class Mix {
        public String title, subtitle;
        public List<Song> songs = new ArrayList<>();
    }

    /** Builds up to 6 daily mixes around the user's favourite artists, refreshed each day. */
    public static List<Mix> dailyMixes() {
        List<Group> artists = new ArrayList<>(repo().artists());
        // rank artists by listening + library size
        Collections.sort(artists, (a, b) -> Long.compare(score(b), score(a)));
        List<Mix> out = new ArrayList<>();
        Random rnd = new Random(daySeed());
        List<Song> all = repo().songs();
        Set<String> used = new HashSet<>();
        for (Group g : artists) {
            if (out.size() >= 6) break;
            if (used.contains(g.title)) continue;
            used.add(g.title);
            Mix m = new Mix();
            m.title = "Mix " + (out.size() + 1);
            List<Song> pool = new ArrayList<>(g.songs);
            Collections.shuffle(pool, rnd);
            m.songs.addAll(pool.subList(0, Math.min(12, pool.size())));
            // sprinkle songs from other artists
            List<Song> others = new ArrayList<>(all);
            Collections.shuffle(others, rnd);
            Set<String> friends = new HashSet<>();
            for (Song s : others) {
                if (m.songs.size() >= 25) break;
                if (!s.artist.equals(g.title) && !m.songs.contains(s)) {
                    m.songs.add(s);
                    friends.add(s.artist);
                }
            }
            Collections.shuffle(m.songs, rnd);
            StringBuilder sb = new StringBuilder(g.title);
            int n = 0;
            for (String f : friends) {
                if (n++ >= 2) break;
                sb.append(", ").append(f);
            }
            m.subtitle = sb.append(" và nhiều hơn").toString();
            if (m.songs.size() >= 2) out.add(m);
        }
        return out;
    }

    private static long score(Group g) {
        long s = g.songs.size() * 30L;
        for (Song song : g.songs) s += store().listenSeconds(song.id);
        return s;
    }

    public static List<Integer> decades() {
        Set<Integer> set = new java.util.TreeSet<>(Collections.reverseOrder());
        for (Song s : repo().songs()) if (s.year > 1900) set.add(s.year / 10 * 10);
        return new ArrayList<>(set);
    }
}
