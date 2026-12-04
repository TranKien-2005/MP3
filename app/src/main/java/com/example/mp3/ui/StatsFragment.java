package com.example.mp3.ui;

import android.animation.ValueAnimator;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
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
import com.example.mp3.model.Song;
import com.example.mp3.player.PlaybackManager;
import com.example.mp3.ui.view.BarChartView;
import com.example.mp3.ui.view.HourStripView;
import com.example.mp3.util.Fonts;
import com.example.mp3.util.Ui;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** "Sổ nghe": listening statistics printed on one ledger page. All text stays upright. */
public class StatsFragment extends BaseFragment implements MainActivity.Scrollable {

    private static final int INK = 0xFF241C15, INK_MUTED = 0xFF6A5A48, CINNABAR = 0xFFB8432F;
    private static final String[] ROMAN = {"I", "II", "III", "IV", "V"};

    private LinearLayout container;
    private NestedScrollView scroll;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inf, @Nullable ViewGroup parent, @Nullable Bundle b) {
        View v = inf.inflate(R.layout.fragment_scroll, parent, false);
        container = v.findViewById(R.id.container);
        scroll = v.findViewById(R.id.scroll);
        Ui.padTop(container);
        return v;
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        if (!hidden) render();
    }

    @Override
    public void scrollToTop() {
        scroll.smoothScrollTo(0, 0);
    }

    private void render() {
        if (container == null || !MusicRepository.get().isLoaded()) return;
        container.removeAllViews();
        LibraryStore st = LibraryStore.get();
        View hero = LayoutInflater.from(requireContext()).inflate(R.layout.view_stats_hero, container, false);
        container.addView(hero);
        hero.findViewById(R.id.history).setOnClickListener(v -> main().openSource(Sources.RECENT, ""));
        hero.findViewById(R.id.settings).setOnClickListener(v -> Sheets.settings(main()));
        Calendar now = Calendar.getInstance();
        ((TextView) hero.findViewById(R.id.month)).setText(String.format(Locale.US, "Tháng %d · %d",
                now.get(Calendar.MONTH) + 1, now.get(Calendar.YEAR)));

        long total = st.totalSeconds();
        countUp(hero.findViewById(R.id.total), total);
        int plays = st.totalPlays();
        ((TextView) hero.findViewById(R.id.total_sub)).setText(
                plays + " lượt nghe · " + st.playCounts().size() + " bài khác nhau");

        LinearLayout stamps = hero.findViewById(R.id.stamps);
        for (String p : personality()) stamp(stamps, p);

        LinearLayout tiles = hero.findViewById(R.id.tiles);
        ledgerCell(tiles, String.valueOf(st.streak()), "Ngày liên tiếp", true);
        ledgerCell(tiles, String.valueOf(st.favorites().size()), "Bài đã thích", false);
        long today = st.daySeconds(LibraryStore.dayKey(new java.util.Date()));
        ledgerCell(tiles, Math.round(today / 60f) + "′", "Hôm nay", false);

        LinearLayout sections = hero.findViewById(R.id.sections);
        if (total == 0) {
            TextView note = inkText(sections, "Sổ còn trống. Hãy nghe vài bài, Aurora sẽ tự ghi lại thói quen nghe nhạc của bạn ở đây.",
                    14, false, INK_MUTED);
            note.setPadding(0, Ui.dp(requireContext(), 14), 0, Ui.dp(requireContext(), 10));
            TextView play = new TextView(requireContext());
            play.setText("Phát ngẫu nhiên");
            play.setTextColor(0xFFEFE6D2);
            play.setTextSize(15);
            play.setTypeface(Fonts.body(requireContext(), true));
            play.setGravity(Gravity.CENTER);
            play.setBackgroundResource(R.drawable.bg_ink_button);
            play.setPadding(Ui.dp(requireContext(), 18), 0, Ui.dp(requireContext(), 22), Ui.dp(requireContext(), 4));
            play.setOnClickListener(v -> PlaybackManager.get().shuffleAll(MusicRepository.get().songs(), "Trộn tất cả"));
            sections.addView(play, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(requireContext(), 46)));
            animateIn();
            return;
        }

        week(sections, st);
        hours(sections, st);
        topSongs(sections);
        topArtists(sections, st);
        animateIn();
    }

    // ------------------------------------------------------------------ building blocks

    private TextView inkText(ViewGroup parent, CharSequence text, float sp, boolean bold, int color) {
        TextView t = new TextView(requireContext());
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(Fonts.body(requireContext(), bold));
        parent.addView(t);
        return t;
    }

    /** A section heading on the ledger: serif title on the left, small caps note on the right, ink rule. */
    private void heading(ViewGroup parent, String title, String note, Runnable onNote) {
        LinearLayout row = new LinearLayout(requireContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.BOTTOM);
        row.setBackgroundResource(R.drawable.rule_ink_bottom);
        row.setPadding(0, 0, 0, Ui.dp(requireContext(), 5));
        TextView t = new TextView(requireContext());
        t.setText(title);
        t.setTextSize(17);
        t.setTextColor(INK);
        t.setTypeface(Fonts.display(requireContext(), true));
        t.setFontFeatureSettings("lnum");
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (note != null) {
            TextView n = new TextView(requireContext());
            n.setTextAppearance(onNote != null ? R.style.Text_Ink_Label : R.style.Text_Ink_Label_Muted);
            n.setText(note);
            if (onNote != null) {
                n.setOnClickListener(v -> onNote.run());
                n.setMinHeight(Ui.dp(requireContext(), 32));
                n.setGravity(Gravity.BOTTOM);
            }
            row.addView(n);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(requireContext(), 20);
        parent.addView(row, lp);
    }

    private void stamp(LinearLayout parent, String text) {
        TextView s = new TextView(requireContext());
        s.setText(text);
        s.setAllCaps(true);
        s.setTextSize(11);
        s.setLetterSpacing(0.14f);
        s.setTextColor(CINNABAR);
        s.setTypeface(Fonts.label(requireContext(), true));
        s.setBackgroundResource(R.drawable.bg_stamp);
        int ph = Ui.dp(requireContext(), 8), pv = Ui.dp(requireContext(), 3);
        s.setPadding(ph, pv, ph, pv);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        if (parent.getChildCount() > 0) lp.setMarginStart(Ui.dp(requireContext(), 10));
        parent.addView(s, lp);
    }

    private void ledgerCell(LinearLayout parent, String value, String label, boolean first) {
        LinearLayout box = new LinearLayout(requireContext());
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(requireContext(), 8);
        box.setPadding(first ? Ui.dp(requireContext(), 2) : Ui.dp(requireContext(), 10), p, p, p);
        if (!first) box.setBackgroundResource(R.drawable.rule_ink_left);
        TextView v = new TextView(requireContext());
        v.setText(value);
        v.setTextSize(26);
        v.setTextColor(INK);
        v.setTypeface(Fonts.display(requireContext(), true));
        v.setFontFeatureSettings("lnum");
        TextView l = new TextView(requireContext());
        l.setTextAppearance(R.style.Text_Ink_Label_Muted);
        l.setTextSize(10);
        l.setText(label);
        box.addView(v);
        box.addView(l);
        box.setContentDescription(value + " " + label);
        parent.addView(box, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
    }

    private void countUp(TextView tv, long seconds) {
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(1400);
        a.setInterpolator(new DecelerateInterpolator(2.2f));
        a.addUpdateListener(v -> {
            long s = (long) (seconds * (float) v.getAnimatedValue());
            long hh = s / 3600, mm = (s % 3600) / 60;
            tv.setText(hh > 0 ? hh + " giờ " + mm + " phút" : mm > 0 ? mm + " phút" : s + " giây");
        });
        a.start();
    }

    // ------------------------------------------------------------------ sections

    private void week(LinearLayout parent, LibraryStore st) {
        String[] names = {"CN", "T2", "T3", "T4", "T5", "T6", "T7"};
        float[] vals = new float[7];
        String[] labels = new String[7];
        String[] valueLabels = new String[7];
        Calendar c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_YEAR, -6);
        long sum = 0;
        for (int i = 0; i < 7; i++) {
            long s = st.daySeconds(LibraryStore.dayKey(c.getTime()));
            vals[i] = s / 60f;
            sum += s;
            labels[i] = i == 6 ? "NAY" : names[c.get(Calendar.DAY_OF_WEEK) - 1];
            valueLabels[i] = s <= 0 ? "–" : Math.round(s / 60f) + "′";
            c.add(Calendar.DAY_OF_YEAR, 1);
        }
        heading(parent, "7 ngày qua", "TB " + Ui.longDuration(sum * 1000 / 7) + "/ngày", null);
        BarChartView ch = new BarChartView(requireContext(), null);
        ch.setColors(Ui.accent(requireContext()), INK);
        ch.setValueLabels(valueLabels);
        ch.setData(vals, labels, 6, 1);
        ch.setContentDescription("Biểu đồ 7 ngày qua, tổng " + Ui.longDuration(sum * 1000));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(requireContext(), 118));
        lp.topMargin = Ui.dp(requireContext(), 8);
        parent.addView(ch, lp);
    }

    private void hours(LinearLayout parent, LibraryStore st) {
        heading(parent, "Giờ trong ngày", null, null);
        HourStripView strip = new HourStripView(requireContext(), null);
        strip.setData(st.hours(), Ui.accent(requireContext()));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(requireContext(), 10);
        parent.addView(strip, lp);
        int peak = strip.peak();
        if (peak >= 0) {
            inkText(parent, String.format(Locale.US, "Giờ vàng %02d:00–%02d:00, lúc bạn nghe nhiều nhất.", peak, (peak + 1) % 24),
                    13, false, INK);
        }
    }

    private void topSongs(LinearLayout parent) {
        List<Song> top = Sources.mostPlayed(5);
        if (top.isEmpty()) return;
        heading(parent, "Top bài hát", "XEM TẤT CẢ →", () -> main().openSource(Sources.MOST, ""));
        for (int i = 0; i < top.size(); i++) {
            final int k = i;
            Song s = top.get(i);
            int plays = LibraryStore.get().playCount(s.id);
            View row = ledgerRow(parent, ROMAN[Math.min(i, ROMAN.length - 1)], s.title, s.artist, plays + " lượt");
            row.setOnClickListener(v -> PlaybackManager.get().playQueue(top, k, "Top bài hát của bạn"));
            row.setOnLongClickListener(v -> {
                main().showOptions(s);
                return true;
            });
        }
    }

    private View ledgerRow(LinearLayout parent, String rank, String title, String sub, String right) {
        LinearLayout row = new LinearLayout(requireContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Ui.dp(requireContext(), 44));
        row.setBackgroundResource(R.drawable.rule_dotted_bottom);
        TextView r = new TextView(requireContext());
        r.setText(rank);
        r.setTextSize(15);
        r.setTextColor(CINNABAR);
        r.setTypeface(Fonts.display(requireContext(), true));
        row.addView(r, new LinearLayout.LayoutParams(Ui.dp(requireContext(), 34), ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView t = new TextView(requireContext());
        SpannableStringBuilder sb = new SpannableStringBuilder(title);
        sb.setSpan(new StyleSpan(Typeface.BOLD), 0, sb.length(), 0);
        int from = sb.length();
        sb.append(" — ").append(sub);
        sb.setSpan(new ForegroundColorSpan(INK_MUTED), from, sb.length(), 0);
        t.setText(sb);
        t.setTextSize(14);
        t.setTextColor(INK);
        t.setTypeface(Fonts.body(requireContext(), false));
        t.setMaxLines(1);
        t.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView n = new TextView(requireContext());
        n.setTextAppearance(R.style.Text_Ink_Label_Muted);
        n.setText(right);
        n.setPadding(Ui.dp(requireContext(), 8), 0, 0, 0);
        row.addView(n);
        row.setContentDescription(rank + ". " + title + ", " + sub + ", " + right);
        row.setForeground(requireContext().getDrawable(android.R.drawable.list_selector_background));
        parent.addView(row);
        return row;
    }

    /** Two stamps: when you listen and how you listen. Plain words, no pictographs. */
    private List<String> personality() {
        List<String> out = new ArrayList<>();
        LibraryStore st = LibraryStore.get();
        long[] h = st.hours();
        long night = 0, morning = 0, day = 0, evening = 0, total = 0;
        for (int i = 0; i < 24; i++) {
            total += h[i];
            if (i >= 22 || i < 4) night += h[i];
            else if (i < 10) morning += h[i];
            else if (i < 17) day += h[i];
            else evening += h[i];
        }
        if (total < 60) {
            out.add("Người mới khám phá");
            return out;
        }
        Map<Long, Integer> pc = st.playCounts();
        HashSet<String> artists = new HashSet<>();
        int plays = 0;
        for (Map.Entry<Long, Integer> e : pc.entrySet()) {
            Song s = MusicRepository.get().byId(e.getKey());
            if (s != null) artists.add(s.artist);
            plays += e.getValue();
        }
        float variety = plays == 0 ? 0 : artists.size() / (float) Math.min(plays, 50);
        long max = Math.max(Math.max(night, morning), Math.max(day, evening));
        if (max == night) out.add("Cú đêm");
        else if (max == morning) out.add("Chim sớm");
        else if (max == day) out.add("Người của ban ngày");
        else out.add("Tín đồ hoàng hôn");
        out.add(variety > 0.5f ? "Nhà thám hiểm" : variety < 0.2f ? "Fan trung thành" : "Cân bằng");
        return out;
    }

    private void topArtists(LinearLayout parent, LibraryStore st) {
        Map<String, Long> secs = new HashMap<>();
        for (Song s : MusicRepository.get().songs()) {
            long v = st.listenSeconds(s.id);
            if (v <= 0) continue;
            Long cur = secs.get(s.artist);
            secs.put(s.artist, (cur == null ? 0 : cur) + v);
        }
        if (secs.isEmpty()) return;
        List<Map.Entry<String, Long>> l = new ArrayList<>(secs.entrySet());
        Collections.sort(l, (a, b) -> Long.compare(b.getValue(), a.getValue()));
        heading(parent, "Top nghệ sĩ", null, null);
        for (int i = 0; i < Math.min(5, l.size()); i++) {
            Map.Entry<String, Long> e = l.get(i);
            final String artist = e.getKey();
            View row = ledgerRow(parent, ROMAN[i], artist, Ui.longDuration(e.getValue() * 1000), "");
            row.setOnClickListener(v -> main().openSource(Sources.ARTIST, artist));
        }
    }

    private void animateIn() {
        for (int i = 0; i < container.getChildCount(); i++) {
            View c = container.getChildAt(i);
            c.setAlpha(0f);
            c.setTranslationY(Ui.dp(requireContext(), 20));
            c.animate().alpha(1f).translationY(0).setStartDelay(Math.min(i, 8) * 60L).setDuration(450)
                    .setInterpolator(new DecelerateInterpolator(1.6f)).start();
        }
    }
}
