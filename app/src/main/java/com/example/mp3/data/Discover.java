package com.example.mp3.data;

import com.example.mp3.model.Song;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Picks music the way a radio host would, using only what the app knows about the library and
 * the listening diary: songs that sound like a seed song ("song radio", autoplay) and the
 * programme of the current part of the day (like a streaming app's "daylist").
 */
public final class Discover {

    private Discover() {
    }

    private static MusicRepository repo() {
        return MusicRepository.get();
    }

    private static LibraryStore store() {
        return LibraryStore.get();
    }

    // ------------------------------------------------------------------ songs like this one

    /**
     * Songs from the library that go well after {@code seed}: same artist, album, folder or era,
     * a similar length, songs played around the same time, plus a little chance. Two songs by the
     * same artist never follow each other when it can be avoided.
     */
    public static List<Song> similarTo(Song seed, int max, Collection<Long> exclude) {
        List<Song> all = repo().songs();
        List<Song> out = new ArrayList<>();
        if (seed == null || all.isEmpty()) return out;
        Set<Long> skip = exclude == null ? new HashSet<>() : new HashSet<>(exclude);
        skip.add(seed.id);

        // songs heard just before or after the seed in the diary were in the same mood
        Map<Long, Double> neighbours = new HashMap<>();
        List<Long> hist = store().history();
        int at = hist.indexOf(seed.id);
        if (at >= 0) {
            for (int d = 1; d <= 4; d++) {
                if (at - d >= 0) neighbours.put(hist.get(at - d), 3.0 / d);
                if (at + d < hist.size()) neighbours.put(hist.get(at + d), 3.0 / d);
            }
        }
        boolean knownArtist = !seed.artist.equals("Nghệ sĩ không rõ");
        int period = LibraryStore.period(Calendar.getInstance().get(Calendar.HOUR_OF_DAY));
        // changes every hour, so the same seed gives a fresh radio later on
        Random rnd = new Random(seed.id * 31 + System.currentTimeMillis() / 3600000L);
        List<double[]> scored = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            Song s = all.get(i);
            if (skip.contains(s.id) || s.isDemo() != seed.isDemo() && !seed.isDemo()) continue;
            double sc = 0;
            if (knownArtist && s.artist.equals(seed.artist)) sc += 6;
            if (s.albumId == seed.albumId && s.album.equals(seed.album) && seed.albumId > 0) sc += 3;
            if (s.folder.equals(seed.folder)) sc += 1.5;
            if (s.year > 0 && seed.year > 0) {
                int dy = Math.abs(s.year - seed.year);
                sc += dy <= 2 ? 2.5 : dy <= 6 ? 1.2 : 0;
            }
            if (s.duration > 0 && seed.duration > 0) {
                sc += Math.min(s.duration, seed.duration) / (double) Math.max(s.duration, seed.duration);
            }
            Double near = neighbours.get(s.id);
            if (near != null) sc += near;
            if (store().isFavorite(s.id)) sc += 1.5;
            sc += Math.min(2, store().playCount(s.id) / 5.0);
            if (store().periodSeconds(s.id, period) > 0) sc += 1;
            sc += rnd.nextDouble() * 3;
            scored.add(new double[]{sc, i});
        }
        Collections.sort(scored, (a, b) -> Double.compare(b[0], a[0]));
        List<Song> pool = new ArrayList<>();
        for (int i = 0; i < Math.min(scored.size(), max * 2); i++) pool.add(all.get((int) scored.get(i)[1]));
        return spreadArtists(pool, seed.artist, max);
    }

    /** Takes songs in order but avoids the same artist twice in a row. */
    private static List<Song> spreadArtists(List<Song> pool, String lastArtist, int max) {
        List<Song> out = new ArrayList<>();
        List<Song> left = new ArrayList<>(pool);
        String last = lastArtist;
        while (!left.isEmpty() && out.size() < max) {
            int pick = 0;
            for (int i = 0; i < Math.min(6, left.size()); i++) {
                if (!left.get(i).artist.equals(last)) {
                    pick = i;
                    break;
                }
            }
            Song s = left.remove(pick);
            out.add(s);
            last = s.artist;
        }
        return out;
    }

    // ------------------------------------------------------------------ programme of the hour

    public static final class Program {
        public String title, slot, blurb;
        public int period;
        public boolean learned;
        public final List<Song> songs = new ArrayList<>();
    }

    private static final String[] PERIOD_NAMES = {"Đêm khuya", "Sáng sớm", "Buổi sáng", "Buổi trưa", "Buổi chiều", "Buổi tối"};

    /** Radio-show names for each part of the day. Upright, plain words: no slang, no emoji. */
    private static final String[][] SHOWS = {
            {"Radio lúc nửa đêm", "Phố đã tắt đèn", "Chuyến tàu đêm", "Trăng trên mái ngói", "Người thức khuya"},
            {"Cà phê sáng", "Nắng sớm bên hiên", "Sương còn trên lá", "Chào ngày mới", "Đường đến lớp"},
            {"Bàn làm việc buổi sáng", "Giờ tập trung", "Sáng nay trời trong", "Ghi chép và giai điệu"},
            {"Nghỉ trưa thong thả", "Giấc trưa ngắn", "Cơm trưa có nhạc", "Nắng đứng bóng"},
            {"Chiều lơ đãng", "Trà chiều", "Gió chiều qua phố", "Hoàng hôn chưa tới"},
            {"Tối nay ở nhà", "Đèn đường vừa lên", "Bữa tối và đĩa than", "Câu chuyện buổi tối"},
    };

    private static final String[] WEEKDAYS = {"Chủ nhật", "Thứ Hai", "Thứ Ba", "Thứ Tư", "Thứ Năm", "Thứ Sáu", "Thứ Bảy"};

    /**
     * The programme for this part of the day: songs you actually listen to at this hour, padded
     * with songs like them, then with forgotten records. Changes with the day and the hour.
     */
    public static Program programNow() {
        Calendar c = Calendar.getInstance();
        int p = LibraryStore.period(c.get(Calendar.HOUR_OF_DAY));
        Program pr = new Program();
        pr.period = p;
        Random rnd = new Random(Sources.daySeed() * 13 + p);
        String[] names = SHOWS[p];
        pr.title = names[rnd.nextInt(names.length)];
        pr.slot = WEEKDAYS[c.get(Calendar.DAY_OF_WEEK) - 1] + String.format(Locale.US, " · %02d:00 – %02d:00",
                LibraryStore.PERIOD_START[p], LibraryStore.PERIOD_END[p]);

        List<Song> all = repo().songs();
        if (all.isEmpty()) return pr;
        // 1. what the diary says you play at this time of day
        List<Song> core = new ArrayList<>();
        for (Song s : all) if (store().periodSeconds(s.id, p) >= 20) core.add(s);
        Collections.sort(core, (a, b) -> Long.compare(store().periodSeconds(b.id, p), store().periodSeconds(a.id, p)));
        if (core.size() > 14) core = new ArrayList<>(core.subList(0, 14));
        Collections.shuffle(core, rnd);
        pr.learned = core.size() >= 3;
        Set<Long> used = new HashSet<>();
        for (Song s : core) if (used.add(s.id)) pr.songs.add(s);
        // 2. songs that sound like them
        for (int i = 0; i < core.size() && pr.songs.size() < 22; i++) {
            for (Song s : similarTo(core.get(i), 3, used)) {
                if (pr.songs.size() >= 22) break;
                if (used.add(s.id)) pr.songs.add(s);
            }
        }
        // 3. a few records you have not played for a while, chosen to suit the hour
        List<Song> rest = new ArrayList<>(all);
        Map<Long, Double> fit = new HashMap<>();
        for (Song s : rest) fit.put(s.id, fit(s, p) + rnd.nextDouble() * 1.5);
        Collections.sort(rest, (a, b) -> Double.compare(fit.get(b.id), fit.get(a.id)));
        for (Song s : rest) {
            if (pr.songs.size() >= 25) break;
            if (used.add(s.id)) pr.songs.add(s);
        }
        // interleave so the learned songs and the new ones alternate a little
        List<Song> mixed = new ArrayList<>(pr.songs);
        Collections.shuffle(mixed, rnd);
        pr.songs.clear();
        pr.songs.addAll(spreadArtists(mixed, "", mixed.size()));

        pr.blurb = pr.learned
                ? PERIOD_NAMES[p] + " bạn hay nghe những bài này. Đài thêm vài đĩa cùng không khí."
                : "Sổ nghe chưa biết " + PERIOD_NAMES[p].toLowerCase(new Locale("vi"))
                + " bạn thích gì, đài chọn thử vài đĩa. Nghe thêm để chương trình hợp gu hơn.";
        return pr;
    }

    /** How well a song suits a part of the day when the diary knows nothing yet. */
    private static double fit(Song s, int p) {
        double min = s.duration / 60000.0;
        double f = 0;
        switch (p) {
            case 0: // late night: long, familiar, loved
                f += Math.min(2, min / 3) + (store().isFavorite(s.id) ? 1.5 : 0);
                break;
            case 1: // early morning: short and fresh
                f += min < 4 ? 1.5 : 0;
                f += System.currentTimeMillis() - s.dateAdded < 30L * 86400000L ? 1 : 0;
                break;
            case 2: // work: rarely played, so nothing pulls attention
            case 4:
                f += store().playCount(s.id) == 0 ? 1.2 : 0;
                f += min > 3 ? 0.8 : 0;
                break;
            default: // noon, evening: favourites and most played
                f += store().isFavorite(s.id) ? 1.5 : 0;
                f += Math.min(1.5, store().playCount(s.id) / 4.0);
        }
        return f;
    }
}
