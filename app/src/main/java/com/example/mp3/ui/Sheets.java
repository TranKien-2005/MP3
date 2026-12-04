package com.example.mp3.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.widget.NestedScrollView;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.mp3.App;
import com.example.mp3.MainActivity;
import com.example.mp3.R;
import com.example.mp3.data.LibraryStore;
import com.example.mp3.data.MusicRepository;
import com.example.mp3.data.Sources;
import com.example.mp3.model.Playlist;
import com.example.mp3.model.Song;
import com.example.mp3.player.AudioFx;
import com.example.mp3.player.PlaybackManager;
import com.example.mp3.ui.adapter.SongAdapter;
import com.example.mp3.ui.view.EqView;
import com.example.mp3.util.ArtLoader;
import com.example.mp3.util.Ui;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;

/** All bottom sheets and dialogs of the app, built programmatically. */
public final class Sheets {

    private Sheets() {
    }

    public interface BoolCallback {
        void on(boolean value);
    }

    public interface PlaylistCallback {
        void on(Playlist p);
    }

    // ------------------------------------------------------------------ building blocks

    private static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(0, Ui.dp(c, 10), 0, Ui.dp(c, 28));
        View handle = new View(c);
        handle.setBackgroundResource(R.drawable.bg_handle);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(c, 40), Ui.dp(c, 4));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = Ui.dp(c, 14);
        l.addView(handle, lp);
        return l;
    }

    private static BottomSheetDialog show(Context c, View content, boolean scroll) {
        BottomSheetDialog d = new BottomSheetDialog(c);
        View root = content;
        if (scroll) {
            NestedScrollView sv = new NestedScrollView(c);
            sv.addView(content);
            root = sv;
        }
        if (content.getBackground() == null) {
            // a drawer of the radio cabinet: walnut, rounded top, brass rim
            root.setBackgroundResource(R.drawable.bg_wood);
            float rad = Ui.dp(c, 28);
            GradientDrawable rim = new GradientDrawable();
            rim.setCornerRadii(new float[]{rad, rad, rad, rad, 0, 0, 0, 0});
            rim.setStroke(Ui.dp(c, 1.5f), 0xB3C9A45C);
            root.setForeground(rim);
            root.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override
                public void getOutline(View v, android.graphics.Outline o) {
                    o.setRoundRect(0, 0, v.getWidth(), (int) (v.getHeight() + rad), rad);
                }
            });
            root.setClipToOutline(true);
        }
        d.setContentView(root);
        d.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        d.getBehavior().setSkipCollapsed(true);
        d.show();
        return d;
    }

    private static TextView heading(Context c, String text) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextAppearance(R.style.Text_H2);
        t.setTextSize(22);
        t.setPadding(Ui.dp(c, 24), Ui.dp(c, 4), Ui.dp(c, 24), Ui.dp(c, 6));
        return t;
    }

    private static TextView caption(Context c, String text) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextAppearance(R.style.Text_Caption);
        t.setPadding(Ui.dp(c, 24), Ui.dp(c, 20), Ui.dp(c, 24), Ui.dp(c, 7));
        android.graphics.drawable.Drawable rule = c.getDrawable(R.drawable.rule_brass_bottom);
        if (rule != null) {
            t.setBackground(new android.graphics.drawable.InsetDrawable(rule, Ui.dp(c, 24), 0, Ui.dp(c, 24), 0));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.dp(c, 6);
        t.setLayoutParams(lp);
        return t;
    }

    private static TextView note(Context c, String text) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextAppearance(R.style.Text_Sub);
        t.setMaxLines(4);
        t.setPadding(Ui.dp(c, 24), 0, Ui.dp(c, 24), Ui.dp(c, 6));
        return t;
    }

    private static View action(ViewGroup parent, int icon, String title, String value, Runnable r) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_action, parent, false);
        ((ImageView) v.findViewById(R.id.icon)).setImageResource(icon);
        ((TextView) v.findViewById(R.id.title)).setText(title);
        TextView val = v.findViewById(R.id.value);
        val.setText(value == null ? "" : value);
        v.setOnClickListener(x -> r.run());
        parent.addView(v);
        return v;
    }

    private static View toggle(ViewGroup parent, int icon, String title, boolean on, BoolCallback cb) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_action, parent, false);
        ((ImageView) v.findViewById(R.id.icon)).setImageResource(icon);
        ((TextView) v.findViewById(R.id.title)).setText(title);
        MaterialSwitch sw = v.findViewById(R.id.toggle);
        sw.setVisibility(View.VISIBLE);
        sw.setChecked(on);
        v.setOnClickListener(x -> {
            sw.setChecked(!sw.isChecked());
            cb.on(sw.isChecked());
        });
        parent.addView(v);
        return v;
    }

    private static View songHeader(ViewGroup parent, Song s) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.sheet_header, parent, false);
        ArtLoader.load((ImageView) v.findViewById(R.id.art), s, 160);
        ((TextView) v.findViewById(R.id.title)).setText(s.title);
        ((TextView) v.findViewById(R.id.subtitle)).setText(s.artist + " • " + s.album);
        parent.addView(v);
        View div = new View(parent.getContext());
        div.setBackgroundColor(0x66C9A45C);
        parent.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
        return v;
    }

    private static ChipGroup chips(Context c, boolean single) {
        ChipGroup g = new ChipGroup(c);
        g.setSingleSelection(single);
        g.setChipSpacingHorizontal(Ui.dp(c, 8));
        g.setPadding(Ui.dp(c, 20), Ui.dp(c, 4), Ui.dp(c, 20), Ui.dp(c, 4));
        return g;
    }

    private static Chip chip(Context c, String text, boolean checkable) {
        Chip ch = new Chip(c);
        ch.setText(text);
        ch.setCheckable(checkable);
        ch.setCheckedIconVisible(false);
        ch.setChipBackgroundColor(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{Ui.accent(c), 0x00000000}));
        ch.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{0xFF241C15, 0xFFF6EAD0}));
        ch.setChipStrokeColor(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{Ui.accent(c), 0xBFC9A45C}));
        ch.setChipStrokeWidth(Ui.dp(c, 1.5f));
        ch.setChipCornerRadius(Ui.dp(c, 6));
        ch.setTypeface(com.example.mp3.util.Fonts.label(c, false));
        return ch;
    }

    private static HorizontalScrollView hscroll(Context c, View child) {
        HorizontalScrollView h = new HorizontalScrollView(c);
        h.setHorizontalScrollBarEnabled(false);
        h.addView(child);
        if (child instanceof ChipGroup) ((ChipGroup) child).setSingleLine(true);
        return h;
    }

    private static Slider slider(Context c, float from, float to, float step, float value) {
        Slider s = new Slider(c);
        s.setValueFrom(from);
        s.setValueTo(to);
        if (step > 0) s.setStepSize(step);
        s.setTickActiveTintList(ColorStateList.valueOf(0x00000000));
        s.setTickInactiveTintList(ColorStateList.valueOf(0x00000000));
        // amber where it has travelled, a faint brass groove ahead
        s.setTrackActiveTintList(ColorStateList.valueOf(Ui.accent(c)));
        s.setTrackInactiveTintList(ColorStateList.valueOf(0x4DC9A45C));
        s.setThumbTintList(ColorStateList.valueOf(0xFFF6EAD0));
        s.setHaloTintList(ColorStateList.valueOf(0x33F5A524));
        s.setValue(Math.max(from, Math.min(to, step > 0 ? Math.round(value / step) * step : value)));
        s.setPadding(Ui.dp(c, 12), 0, Ui.dp(c, 12), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Ui.dp(c, 12), 0, Ui.dp(c, 12), 0);
        s.setLayoutParams(lp);
        return s;
    }

    private static MaterialButton button(Context c, String text, boolean tonal) {
        MaterialButton b = new MaterialButton(c, null, tonal
                ? com.google.android.material.R.attr.materialButtonOutlinedStyle
                : com.google.android.material.R.attr.materialButtonStyle);
        b.setText(text);
        b.setAllCaps(false);
        b.setCornerRadius(Ui.dp(c, 6));
        b.setMinHeight(Ui.dp(c, 48));
        b.setTypeface(com.example.mp3.util.Fonts.body(c, true));
        if (!tonal) {
            b.setBackgroundTintList(ColorStateList.valueOf(Ui.accent(c)));
            b.setTextColor(0xFF241C15);
        } else {
            b.setTextColor(0xFFF6EAD0);
            b.setStrokeColor(ColorStateList.valueOf(0xBFC9A45C));
            b.setStrokeWidth(Ui.dp(c, 1.5f));
        }
        return b;
    }

    private static LinearLayout buttonRow(Context c, MaterialButton... bs) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(Ui.dp(c, 20), Ui.dp(c, 14), Ui.dp(c, 20), 0);
        for (int i = 0; i < bs.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            if (i > 0) lp.setMarginStart(Ui.dp(c, 10));
            row.addView(bs[i], lp);
        }
        return row;
    }

    // ------------------------------------------------------------------ song options

    public static void songOptions(MainActivity a, Song s) {
        songOptions(a, s, null, null);
    }

    public static void songOptions(MainActivity a, Song s, String extraLabel, Runnable extra) {
        LinearLayout col = column(a);
        songHeader(col, s);
        final BottomSheetDialog[] d = new BottomSheetDialog[1];
        PlaybackManager pm = PlaybackManager.get();
        action(col, R.drawable.ic_play_next, "Phát tiếp theo", null, () -> {
            boolean idle = pm.current() == null;
            pm.playNext(s);
            toast(a, idle ? "Đang phát: " + s.title : "Sẽ phát tiếp: " + s.title);
            d[0].dismiss();
        });
        action(col, R.drawable.ic_queue, "Thêm vào hàng đợi", null, () -> {
            pm.addToQueue(s);
            toast(a, "Đã thêm vào hàng đợi");
            d[0].dismiss();
        });
        if (!s.live) {
            action(col, R.drawable.ic_wave, "Phát đài từ bài này", "Nhạc hợp không khí", () -> {
                d[0].dismiss();
                songRadio(a, s);
            });
        }
        boolean fav = LibraryStore.get().isFavorite(s.id);
        String likeLabel = s.live ? (fav ? "Bỏ lưu đài" : "Lưu đài này") : fav ? "Bỏ thích" : "Thích";
        action(col, fav ? R.drawable.ic_heart : R.drawable.ic_heart_outline, likeLabel, null, () -> {
            boolean now = LibraryStore.get().toggleFavorite(s);
            toast(a, s.live ? (now ? "Đã lưu đài vào Sóng · Đã lưu" : "Đã bỏ lưu đài")
                    : now ? "Đã thêm vào Bài hát đã thích" : "Đã bỏ thích");
            d[0].dismiss();
        });
        if (!s.live) {
            action(col, R.drawable.ic_playlist_add, "Thêm vào playlist", null, () -> {
                d[0].dismiss();
                addToPlaylist(a, Collections.singletonList(s));
            });
        }
        String dl = com.example.mp3.data.Online.downloadUrl(s);
        if (dl != null) {
            action(col, R.drawable.ic_download, "Tải về Tủ đĩa", "Nghệ sĩ cho phép tải", () -> {
                d[0].dismiss();
                download(a, s, dl);
            });
        }
        if (extra != null) {
            action(col, R.drawable.ic_delete, extraLabel, null, () -> {
                d[0].dismiss();
                extra.run();
            });
        }
        if (!s.isOnline()) {
            action(col, R.drawable.ic_album, "Đi tới album", s.album, () -> {
                d[0].dismiss();
                a.openSource(Sources.ALBUM, s.album + "\u0000" + s.albumId);
            });
            action(col, R.drawable.ic_person, "Đi tới nghệ sĩ", s.artist, () -> {
                d[0].dismiss();
                a.openSource(Sources.ARTIST, s.artist);
            });
        }
        action(col, R.drawable.ic_share, "Chia sẻ", null, () -> {
            d[0].dismiss();
            share(a, s);
        });
        action(col, R.drawable.ic_info, s.live ? "Thông tin đài" : "Thông tin bài hát", null, () -> {
            d[0].dismiss();
            songInfo(a, s);
        });
        if (!s.isDemo() && s.uri.startsWith("content://")) {
            action(col, R.drawable.ic_ringtone, "Đặt làm nhạc chuông", null, () -> {
                d[0].dismiss();
                setRingtone(a, s);
            });
        }
        if (!s.isDemo() && !s.isOnline()) {
            action(col, R.drawable.ic_delete, "Xoá khỏi máy", null, () -> {
                d[0].dismiss();
                confirm(a, "Xoá bài hát?", "\"" + s.title + "\" sẽ bị xoá vĩnh viễn khỏi bộ nhớ máy.", "Xoá",
                        () -> a.deleteSong(s));
            });
        }
        d[0] = show(a, col, true);
    }

    public static void playerOptions(MainActivity a, Song s, NowPlayingController np) {
        LinearLayout col = column(a);
        songHeader(col, s);
        final BottomSheetDialog[] d = new BottomSheetDialog[1];
        if (!s.live) {
            action(col, R.drawable.ic_share, "In thẻ lời để chia sẻ", "Dòng đang hát", () -> {
                d[0].dismiss();
                com.example.mp3.data.Lyrics.Line line = np.currentLine();
                if (line == null) {
                    toast(a, "Bài này chưa có lời để in thẻ");
                    return;
                }
                com.example.mp3.util.LyricCard.share(a, s, line.text, line.time);
            });
            action(col, R.drawable.ic_wave, "Phát đài từ bài này", "Nhạc hợp không khí", () -> {
                d[0].dismiss();
                songRadio(a, s);
            });
            action(col, R.drawable.ic_playlist_add, "Thêm vào playlist", null, () -> {
                d[0].dismiss();
                addToPlaylist(a, Collections.singletonList(s));
            });
        }
        String dl = com.example.mp3.data.Online.downloadUrl(s);
        if (dl != null) {
            action(col, R.drawable.ic_download, "Tải về Tủ đĩa", "Nghệ sĩ cho phép tải", () -> {
                d[0].dismiss();
                download(a, s, dl);
            });
        }
        if (!s.isOnline()) {
            action(col, R.drawable.ic_album, "Đi tới album", s.album, () -> {
                d[0].dismiss();
                a.openSource(Sources.ALBUM, s.album + "\u0000" + s.albumId);
            });
            action(col, R.drawable.ic_person, "Đi tới nghệ sĩ", s.artist, () -> {
                d[0].dismiss();
                a.openSource(Sources.ARTIST, s.artist);
            });
        }
        action(col, R.drawable.ic_album, "Kiểu hiển thị", com.example.mp3.ui.view.ArtStage.NAMES[
                Math.max(0, Math.min(3, LibraryStore.get().artStyle()))] + " · chạm để đổi", () -> {
            d[0].dismiss();
            np.toggleArtStyle();
        });
        toggle(col, R.drawable.ic_wave, "Phổ âm thanh thật (cần quyền micro)",
                LibraryStore.get().realVisualizer(), on -> {
                    d[0].dismiss();
                    np.toggleRealVisualizer();
                });
        if (!s.live) {
            action(col, R.drawable.ic_upload, "Nhập lời bài hát (.lrc)", null, () -> {
                d[0].dismiss();
                np.importLyrics();
            });
            action(col, R.drawable.ic_edit, "Viết lời bài hát", null, () -> {
                d[0].dismiss();
                writeLyrics(a, s);
            });
        }
        action(col, R.drawable.ic_share, "Chia sẻ", null, () -> {
            d[0].dismiss();
            share(a, s);
        });
        action(col, R.drawable.ic_info, "Thông tin bài hát", null, () -> {
            d[0].dismiss();
            songInfo(a, s);
        });
        d[0] = show(a, col, true);
    }

    /** "Song radio": this song, then an endless run of music that suits it. */
    public static void songRadio(MainActivity a, Song s) {
        PlaybackManager pm = PlaybackManager.get();
        if (s.isOnline()) {
            toast(a, "Đang dò những bài giống \"" + s.title + "\"…");
            com.example.mp3.data.Online.moreLike(s, Collections.singletonList(s.id), (more, err) -> {
                List<Song> q = new ArrayList<>();
                q.add(s);
                if (more != null) q.addAll(more);
                startRadio(q, "Đài " + s.title);
                if (err != null) toast(a, err);
            });
            return;
        }
        List<Song> q = Sources.resolve(Sources.SONG_RADIO, String.valueOf(s.id)).songs;
        if (q.size() <= 1) {
            toast(a, "Tủ đĩa còn ít bài, chưa đủ để lập đài");
            return;
        }
        startRadio(q, "Đài " + s.title);
        toast(a, "Đài " + s.title + ": " + (q.size() - 1) + " bài hợp không khí, hết sẽ tự phát tiếp");
    }

    /** The seed song keeps playing if it is already on; the rest of the queue becomes the radio. */
    private static void startRadio(List<Song> q, String name) {
        PlaybackManager pm = PlaybackManager.get();
        if (!q.isEmpty() && q.get(0).equals(pm.current())) pm.replaceUpcoming(q.subList(1, q.size()), name);
        else pm.playQueue(q, 0, name);
    }

    private static void download(MainActivity a, Song s, String url) {
        String name = (s.artist + " - " + s.title).replaceAll("[\\\\/:*?\"<>|]", "_") + ".mp3";
        String err = com.example.mp3.data.MusicImporter.download(a, url, name);
        toast(a, err == null ? "Đang tải \"" + s.title + "\" về Tủ đĩa…" : err);
    }

    private static void setRingtone(MainActivity a, Song s) {
        if (android.os.Build.VERSION.SDK_INT >= 23 && !android.provider.Settings.System.canWrite(a)) {
            dress(new MaterialAlertDialogBuilder(a).setTitle("Cần cấp quyền")
                    .setMessage("Để đặt nhạc chuông, hãy bật \"Cho phép sửa đổi cài đặt hệ thống\" cho Aurora Music, rồi quay lại thử lại.")
                    .setNegativeButton("Huỷ", null)
                    .setPositiveButton("Mở cài đặt", (dlg, w) -> {
                        try {
                            a.startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS,
                                    Uri.parse("package:" + a.getPackageName())));
                        } catch (Exception e) {
                            toast(a, "Không mở được cài đặt");
                        }
                    }).show());
            return;
        }
        try {
            android.media.RingtoneManager.setActualDefaultRingtoneUri(a,
                    android.media.RingtoneManager.TYPE_RINGTONE, Uri.parse(s.uri));
            toast(a, "Đã đặt \"" + s.title + "\" làm nhạc chuông");
        } catch (Exception e) {
            toast(a, "Không đặt được nhạc chuông");
        }
    }

    private static void share(Context c, Song s) {
        Intent i = new Intent(Intent.ACTION_SEND);
        String text = "Đang nghe \"" + s.title + "\" – " + s.artist + " trên Aurora Music";
        i.putExtra(Intent.EXTRA_TEXT, text);
        if (s.uri.startsWith("content://")) {
            i.setType("audio/*");
            i.putExtra(Intent.EXTRA_STREAM, Uri.parse(s.uri));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } else {
            i.setType("text/plain");
        }
        c.startActivity(Intent.createChooser(i, "Chia sẻ bài hát"));
    }

    private static void writeLyrics(MainActivity a, Song s) {
        FrameLayout box = new FrameLayout(a);
        TextInputLayout til = new TextInputLayout(a);
        TextInputEditText et = new TextInputEditText(til.getContext());
        et.setHint("[00:12.00] Dòng lời đầu tiên\n[00:15.50] Dòng tiếp theo…\n(hoặc chỉ dán lời không có thời gian)");
        et.setMinLines(6);
        et.setGravity(Gravity.TOP);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        til.addView(et);
        box.setPadding(Ui.dp(a, 20), Ui.dp(a, 8), Ui.dp(a, 20), 0);
        box.addView(til);
        dress(new MaterialAlertDialogBuilder(a)
                .setTitle("Lời bài hát: " + s.title)
                .setView(box)
                .setNegativeButton("Huỷ", null)
                .setPositiveButton("Lưu", (dlg, w) -> {
                    String t = et.getText() == null ? "" : et.getText().toString();
                    if (com.example.mp3.data.Lyrics.parse(t) == null) {
                        toast(a, "Lời trống");
                        return;
                    }
                    com.example.mp3.data.Lyrics.saveText(a, s, t);
                    toast(a, "Đã lưu lời bài hát");
                    a.reloadLyrics();
                })
                .show());
    }

    @SuppressLint("SetTextI18n")
    public static void songInfo(Context c, Song s) {
        LibraryStore st = LibraryStore.get();
        StringBuilder sb = new StringBuilder();
        sb.append("Tên: ").append(s.title)
                .append("\nNghệ sĩ: ").append(s.artist)
                .append("\nAlbum: ").append(s.album);
        if (s.year > 0) sb.append("\nNăm: ").append(s.year);
        if (s.live) sb.append("\nPhát trực tiếp").append(s.genre == null || s.genre.isEmpty() ? "" : "\nThể loại: " + s.genre);
        else sb.append("\nThời lượng: ").append(Ui.time(s.duration));
        if (s.isOnline()) sb.append("\nNguồn: ").append(s.live ? "Radio Browser" : "Audius (nghệ sĩ độc lập)");
        if (s.size > 0) sb.append(String.format(Locale.US, "\nDung lượng: %.1f MB", s.size / 1048576f));
        sb.append("\n\nLượt nghe: ").append(st.playCount(s.id))
                .append("\nĐã nghe: ").append(Ui.longDuration(st.listenSeconds(s.id) * 1000));
        long last = st.lastPlayed(s.id);
        if (last > 0) sb.append("\nLần cuối: ").append(android.text.format.DateUtils
                .getRelativeTimeSpanString(last, System.currentTimeMillis(), 60000));
        if (s.path != null) sb.append("\n\nĐường dẫn: ").append(s.path);
        final TextView tv = new TextView(c);
        tv.setText(sb.toString());
        tv.setTextColor(0xFFF6EAD0);
        tv.setTypeface(com.example.mp3.util.Fonts.body(c, false));
        tv.setTextSize(14);
        tv.setLineSpacing(0, 1.25f);
        tv.setTextIsSelectable(true);
        tv.setPadding(Ui.dp(c, 24), Ui.dp(c, 8), Ui.dp(c, 24), 0);
        dress(new MaterialAlertDialogBuilder(c).setTitle("Thông tin bài hát").setView(tv)
                .setPositiveButton("Đóng", null).show());
        if (s.isOnline()) return; // reading tags would download the whole stream
        // technical details in the background
        Handler main = new Handler(Looper.getMainLooper());
        Executors.newSingleThreadExecutor().execute(() -> {
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            try {
                r.setDataSource(c, Uri.parse(s.uri));
                String br = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE);
                String mime = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE);
                String genre = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE);
                StringBuilder extra = new StringBuilder();
                if (mime != null) extra.append("\nĐịnh dạng: ").append(mime);
                if (br != null) extra.append("\nBitrate: ").append(Integer.parseInt(br) / 1000).append(" kbps");
                if (Build.VERSION.SDK_INT >= 31) {
                    String sr = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE);
                    if (sr != null) extra.append("\nTần số mẫu: ").append(sr).append(" Hz");
                }
                if (genre != null) extra.append("\nThể loại: ").append(genre);
                if (extra.length() > 0) main.post(() -> tv.append("\n" + extra));
            } catch (Exception ignored) {
            } finally {
                try {
                    r.release();
                } catch (Exception ignored) {
                }
            }
        });
    }

    // ------------------------------------------------------------------ playlists

    public static void addToPlaylist(MainActivity a, List<Song> songs) {
        for (Song s : songs) LibraryStore.get().rememberOnline(s);
        LinearLayout col = column(a);
        col.addView(heading(a, "Thêm vào playlist"));
        col.addView(note(a, songs.size() == 1 ? songs.get(0).title : songs.size() + " bài hát"));
        final BottomSheetDialog[] d = new BottomSheetDialog[1];
        action(col, R.drawable.ic_add, "Tạo playlist mới", null, () -> {
            d[0].dismiss();
            createPlaylist(a, p -> {
                List<Long> ids = new ArrayList<>();
                for (Song s : songs) ids.add(s.id);
                LibraryStore.get().addAllToPlaylist(p, ids);
                toast(a, "Đã thêm vào " + p.name);
            });
        });
        for (Playlist p : LibraryStore.get().playlists()) {
            action(col, R.drawable.ic_queue, p.name, p.songIds.size() + " bài", () -> {
                d[0].dismiss();
                if (songs.size() == 1) {
                    boolean ok = LibraryStore.get().addToPlaylist(p, songs.get(0).id);
                    toast(a, ok ? "Đã thêm vào " + p.name : "Bài này đã có trong " + p.name);
                } else {
                    List<Long> ids = new ArrayList<>();
                    for (Song s : songs) ids.add(s.id);
                    LibraryStore.get().addAllToPlaylist(p, ids);
                    toast(a, "Đã thêm " + songs.size() + " bài vào " + p.name);
                }
            });
        }
        d[0] = show(a, col, true);
    }

    public static void createPlaylist(Context c, PlaylistCallback cb) {
        nameDialog(c, "Playlist mới", "", "Tạo", name -> {
            Playlist p = LibraryStore.get().createPlaylist(name);
            if (cb != null) cb.on(p);
        });
    }

    public interface TextCallback {
        void on(String text);
    }

    public static void nameDialog(Context c, String title, String initial, String ok, TextCallback cb) {
        FrameLayout box = new FrameLayout(c);
        TextInputLayout til = new TextInputLayout(c);
        til.setHint("Tên playlist");
        TextInputEditText et = new TextInputEditText(til.getContext());
        et.setSingleLine(true);
        et.setText(initial);
        til.addView(et);
        box.setPadding(Ui.dp(c, 22), Ui.dp(c, 8), Ui.dp(c, 22), 0);
        box.addView(til);
        androidx.appcompat.app.AlertDialog dlg = new MaterialAlertDialogBuilder(c)
                .setTitle(title)
                .setView(box)
                .setNegativeButton("Huỷ", null)
                .setPositiveButton(ok, (x, w) -> {
                    String n = et.getText() == null ? "" : et.getText().toString().trim();
                    if (n.isEmpty()) n = "Playlist của tôi #" + (LibraryStore.get().playlists().size() + 1);
                    cb.on(n);
                })
                .create();
        dlg.setOnShowListener(x -> {
            et.requestFocus();
            if (dlg.getWindow() != null) {
                dlg.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
            }
        });
        dlg.show();
        dress(dlg);
    }

    public static void confirm(Context c, String title, String msg, String ok, Runnable r) {
        dress(new MaterialAlertDialogBuilder(c).setTitle(title).setMessage(msg)
                .setNegativeButton("Huỷ", null)
                .setPositiveButton(ok, (d, w) -> r.run()).show());
    }

    // ------------------------------------------------------------------ add music

    public static void addMusic(MainActivity a) {
        LinearLayout col = column(a);
        col.addView(heading(a, "Thêm nhạc vào thư viện"));
        col.addView(note(a, "Bài hát được lưu vào thư mục Music/" + com.example.mp3.data.MusicImporter.FOLDER
                + " trên máy, nghe offline được và không mất khi cài lại app."));
        final BottomSheetDialog[] d = new BottomSheetDialog[1];
        action(col, R.drawable.ic_upload, "Tải lên từ máy", "MP3, FLAC, M4A…", () -> {
            d[0].dismiss();
            a.pickMusicFiles();
        });
        action(col, R.drawable.ic_folder, "Từ Google Drive / Tải xuống", null, () -> {
            d[0].dismiss();
            toast(a, "Trong trình chọn tệp, mở menu ba gạch để chọn Drive hoặc Tải xuống");
            a.pickMusicFiles();
        });
        action(col, R.drawable.ic_download, "Tải từ đường link", "URL tệp nhạc", () -> {
            d[0].dismiss();
            linkDialog(a);
        });
        action(col, R.drawable.ic_refresh, "Quét lại nhạc trên máy", null, () -> {
            d[0].dismiss();
            if (!MusicRepository.hasPermission(a)) a.requestMusicPermission();
            else MusicRepository.get().load();
            toast(a, "Đang quét thư viện…");
        });
        col.addView(caption(a, "Mẹo"));
        col.addView(note(a, "Từ Zalo, Messenger, Drive hay Trình quản lý tệp: bấm Chia sẻ → Aurora Music để thêm nhanh nhiều bài cùng lúc."));
        d[0] = show(a, col, true);
    }

    public static void linkDialog(MainActivity a) {
        FrameLayout box = new FrameLayout(a);
        TextInputLayout til = new TextInputLayout(a);
        til.setHint("https://…/bai-hat.mp3");
        TextInputEditText et = new TextInputEditText(til.getContext());
        et.setSingleLine(true);
        et.setInputType(android.text.InputType.TYPE_TEXT_VARIATION_URI);
        android.content.ClipboardManager cm = (android.content.ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
        try {
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip() != null && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence clip = cm.getPrimaryClip().getItemAt(0).getText();
                if (clip != null && clip.toString().trim().startsWith("http")) et.setText(clip.toString().trim());
            }
        } catch (Exception ignored) {
        }
        til.addView(et);
        box.setPadding(Ui.dp(a, 22), Ui.dp(a, 8), Ui.dp(a, 22), 0);
        box.addView(til);
        dress(new MaterialAlertDialogBuilder(a)
                .setTitle("Tải nhạc từ đường link")
                .setMessage("Dán link trực tiếp tới tệp nhạc. Tiến trình hiện ở thanh thông báo.")
                .setView(box)
                .setNegativeButton("Huỷ", null)
                .setPositiveButton("Tải về", (x, w) -> {
                    String err = com.example.mp3.data.MusicImporter.download(a,
                            et.getText() == null ? "" : et.getText().toString());
                    toast(a, err == null ? "Đang tải… bài hát sẽ tự xuất hiện trong thư viện" : err);
                })
                .show());
    }

    // ------------------------------------------------------------------ queue

    public static void queue(MainActivity a) {
        PlaybackManager pm = PlaybackManager.get();
        LinearLayout col = column(a);
        col.setPadding(0, Ui.dp(a, 10), 0, 0);
        // "Chồng đĩa chờ": the queue printed on a sheet of paper
        long totalMs = 0;
        for (Song s : pm.queue()) totalMs += s.duration;
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPadding(Ui.dp(a, 20), Ui.dp(a, 2), Ui.dp(a, 20), Ui.dp(a, 6));
        TextView label = new TextView(a);
        label.setTextAppearance(R.style.Text_Ink_Label_Muted);
        label.setText("Hàng đợi · " + pm.queue().size() + " bài · " + Ui.time(totalMs));
        TextView title = new TextView(a);
        title.setText("Chồng đĩa chờ");
        title.setTextSize(26);
        title.setTextColor(0xFF241C15);
        title.setTypeface(com.example.mp3.util.Fonts.display(a, true));
        TextView from = new TextView(a);
        from.setTextAppearance(R.style.Text_Ink_Muted);
        from.setText("Đang phát từ " + (pm.source().isEmpty() ? "Thư viện" : pm.source()));
        View rule = new View(a);
        rule.setBackgroundResource(R.drawable.rule_double);
        head.addView(label);
        head.addView(title);
        head.addView(from);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 4));
        rlp.topMargin = Ui.dp(a, 8);
        head.addView(rule, rlp);
        col.addView(head);
        final BottomSheetDialog[] d = new BottomSheetDialog[1];
        RecyclerView rv = new RecyclerView(a);
        rv.setLayoutManager(new LinearLayoutManager(a));
        SongAdapter adapter = new SongAdapter(new SongAdapter.Callbacks() {
            @Override
            public void onSongClick(int position, Song song) {
                pm.jumpTo(position);
            }

            @Override
            public void onSongMore(int position, Song song) {
            }
        }).subtitle(SongAdapter.SUB_QUEUE).paper(true);
        ItemTouchHelper helper = new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(
                ItemTouchHelper.UP | ItemTouchHelper.DOWN, ItemTouchHelper.START | ItemTouchHelper.END) {
            @Override
            public boolean onMove(RecyclerView r, RecyclerView.ViewHolder from, RecyclerView.ViewHolder to) {
                int f = from.getBindingAdapterPosition(), t = to.getBindingAdapterPosition();
                adapter.move(f, t);
                pm.move(f, t);
                return true;
            }

            @Override
            public int getSwipeDirs(RecyclerView r, RecyclerView.ViewHolder vh) {
                return vh.getBindingAdapterPosition() == pm.index() ? 0 : super.getSwipeDirs(r, vh);
            }

            @Override
            public void onSwiped(RecyclerView.ViewHolder vh, int dir) {
                int p = vh.getBindingAdapterPosition();
                pm.removeAt(p);
                adapter.removeAt(p);
            }

            @Override
            public void onSelectedChanged(RecyclerView.ViewHolder vh, int state) {
                super.onSelectedChanged(vh, state);
                if (vh != null && state == ItemTouchHelper.ACTION_STATE_DRAG) {
                    // a lifted paper slip: lighter paper and a soft shadow, kept straight
                    vh.itemView.setBackgroundColor(0xFFF6EFDF);
                    vh.itemView.setElevation(Ui.dp(a, 8));
                }
            }

            @Override
            public void clearView(RecyclerView r, RecyclerView.ViewHolder vh) {
                super.clearView(r, vh);
                vh.itemView.setBackgroundResource(0);
                vh.itemView.setElevation(0);
            }

            @Override
            public boolean isLongPressDragEnabled() {
                return false;
            }
        });
        adapter.setDragHelper(helper);
        helper.attachToRecyclerView(rv);
        adapter.setItems(pm.queue());
        rv.setAdapter(adapter);
        int h = (int) (a.getResources().getDisplayMetrics().heightPixels * 0.58f);
        col.addView(rv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h));
        rv.scrollToPosition(Math.max(0, pm.index()));

        TextView clear = new TextView(a);
        clear.setText("Xoá bài tiếp theo");
        clear.setBackgroundResource(R.drawable.bg_ink_outline);
        TextView save = new TextView(a);
        save.setText("Lưu thành playlist");
        save.setBackgroundResource(R.drawable.bg_ink_button);
        for (TextView b : new TextView[]{clear, save}) {
            b.setGravity(Gravity.CENTER);
            b.setTextSize(15);
            b.setTypeface(com.example.mp3.util.Fonts.body(a, true));
        }
        clear.setTextColor(0xFF241C15);
        save.setTextColor(0xFFEFE6D2);
        save.setPadding(0, 0, Ui.dp(a, 3), Ui.dp(a, 4));
        clear.setOnClickListener(v -> {
            pm.clearUpcoming();
            adapter.setItems(pm.queue());
        });
        save.setOnClickListener(v -> nameDialog(a, "Lưu hàng đợi", pm.source(), "Lưu", name -> {
            Playlist p = LibraryStore.get().createPlaylist(name);
            List<Long> ids = new ArrayList<>();
            for (Song s : pm.queue()) ids.add(s.id);
            LibraryStore.get().addAllToPlaylist(p, ids);
            toast(a, "Đã lưu playlist \"" + name + "\"");
        }));
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(Ui.dp(a, 20), Ui.dp(a, 10), Ui.dp(a, 20), Ui.dp(a, 22));
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, Ui.dp(a, 52), 1);
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(0, Ui.dp(a, 52), 1);
        l2.setMarginStart(Ui.dp(a, 10));
        row.addView(clear, l1);
        row.addView(save, l2);
        col.addView(row);
        // print the whole sheet on paper; round the top like the sheet itself
        col.setBackgroundResource(R.drawable.bg_paper);
        final float radius = Ui.dp(a, 28);
        col.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), (int) (v.getHeight() + radius), radius);
            }
        });
        col.setClipToOutline(true);
        d[0] = show(a, col, false);
    }

    // ------------------------------------------------------------------ sleep timer

    public static void sleepTimer(MainActivity a, Runnable onChange) {
        PlaybackManager pm = PlaybackManager.get();
        LinearLayout col = column(a);
        col.addView(heading(a, "Hẹn giờ tắt nhạc"));
        col.addView(note(a, "Nhạc nhỏ dần trong 30 giây cuối rồi tự dừng, như vặn nhỏ núm âm lượng trước khi ngủ."));
        final BottomSheetDialog[] d = new BottomSheetDialog[1];
        if (pm.sleepActive()) {
            TextView status = new TextView(a);
            status.setTypeface(com.example.mp3.util.Fonts.label(a, false));
            status.setTextSize(34);
            status.setTextColor(0xFFF6EAD0);
            status.setGravity(Gravity.CENTER);
            status.setBackgroundResource(R.drawable.bg_time_plate);
            status.setPadding(Ui.dp(a, 22), Ui.dp(a, 6), Ui.dp(a, 22), Ui.dp(a, 6));
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.gravity = Gravity.CENTER_HORIZONTAL;
            slp.topMargin = Ui.dp(a, 12);
            slp.bottomMargin = Ui.dp(a, 4);
            col.addView(status, slp);
            Handler hd = new Handler(Looper.getMainLooper());
            Runnable tick = new Runnable() {
                @Override
                public void run() {
                    status.setText(pm.sleepAfterSong() ? "Hết bài hiện tại" : Ui.time(pm.sleepRemaining()));
                    if (status.isAttachedToWindow()) hd.postDelayed(this, 500);
                }
            };
            status.post(tick);
            MaterialButton off = button(a, "Tắt hẹn giờ", true);
            off.setOnClickListener(v -> {
                pm.cancelSleep();
                toast(a, "Đã tắt hẹn giờ");
                onChange.run();
                d[0].dismiss();
            });
            col.addView(buttonRow(a, off));
            col.addView(caption(a, "Đặt lại"));
        }
        ChipGroup g = chips(a, true);
        int[] mins = {5, 10, 15, 30, 45, 60, 90, 120};
        for (int m : mins) {
            Chip ch = chip(a, m < 60 ? m + " phút" : (m / 60) + (m % 60 == 0 ? " giờ" : " giờ " + m % 60), true);
            ch.setOnClickListener(v -> {
                pm.setSleepTimer(m);
                toast(a, "Nhạc sẽ tắt sau " + ch.getText());
                onChange.run();
                d[0].dismiss();
            });
            g.addView(ch);
        }
        Chip end = chip(a, "Hết bài này", true);
        end.setOnClickListener(v -> {
            pm.setSleepAfterSong();
            toast(a, "Nhạc sẽ dừng khi hết bài hiện tại");
            onChange.run();
            d[0].dismiss();
        });
        g.addView(end);
        col.addView(g);
        col.addView(caption(a, "Tuỳ chỉnh"));
        TextView val = new TextView(a);
        val.setTextAppearance(R.style.Text_Title);
        val.setPadding(Ui.dp(a, 24), 0, Ui.dp(a, 24), 0);
        col.addView(val);
        Slider s = slider(a, 1, 180, 1, 25);
        val.setText("25 phút");
        s.addOnChangeListener((sl, v, user) -> val.setText((int) v + " phút"));
        col.addView(s);
        MaterialButton set = button(a, "Bắt đầu hẹn giờ", false);
        set.setOnClickListener(v -> {
            pm.setSleepTimer((int) s.getValue());
            toast(a, "Nhạc sẽ tắt sau " + (int) s.getValue() + " phút");
            onChange.run();
            d[0].dismiss();
        });
        col.addView(buttonRow(a, set));
        d[0] = show(a, col, true);
    }

    // ------------------------------------------------------------------ speed & pitch

    public static void speed(MainActivity a, Runnable onChange) {
        PlaybackManager pm = PlaybackManager.get();
        LinearLayout col = column(a);
        col.addView(heading(a, "Tốc độ & cao độ"));
        if (Build.VERSION.SDK_INT < 23) {
            col.addView(note(a, "Cần Android 6.0 trở lên."));
            show(a, col, true);
            return;
        }
        col.addView(note(a, "Thử chế độ Nightcore hay Slowed để có “vibe” khác cho bài hát quen thuộc."));
        TextView sv = new TextView(a), pv = new TextView(a);
        Slider speed = slider(a, 0.5f, 2f, 0.05f, pm.speed());
        Slider pitch = slider(a, 0.5f, 2f, 0.05f, pm.pitch());
        Runnable label = () -> {
            sv.setText(String.format(Locale.US, "Tốc độ: %.2f×", speed.getValue()));
            pv.setText(String.format(Locale.US, "Cao độ: %.2f×", pitch.getValue()));
        };
        ChipGroup g = chips(a, true);
        String[] names = {"Bình thường", "Nightcore", "Slowed", "Podcast 1.5×", "Chipmunk", "Trầm ấm"};
        float[][] vals = {{1f, 1f}, {1.25f, 1.25f}, {0.85f, 0.88f}, {1.5f, 1f}, {1.3f, 1.6f}, {0.95f, 0.85f}};
        for (int i = 0; i < names.length; i++) {
            final int k = i;
            Chip ch = chip(a, names[i], true);
            ch.setOnClickListener(v -> {
                speed.setValue(vals[k][0]);
                pitch.setValue(vals[k][1]);
                pm.setSpeed(vals[k][0], vals[k][1]);
                label.run();
                onChange.run();
            });
            g.addView(ch);
        }
        col.addView(hscroll(a, g));
        sv.setTextAppearance(R.style.Text_Title);
        pv.setTextAppearance(R.style.Text_Title);
        sv.setPadding(Ui.dp(a, 24), Ui.dp(a, 16), 0, 0);
        pv.setPadding(Ui.dp(a, 24), Ui.dp(a, 8), 0, 0);
        col.addView(sv);
        col.addView(speed);
        col.addView(pv);
        col.addView(pitch);
        label.run();
        Slider.OnSliderTouchListener commit = new Slider.OnSliderTouchListener() {
            @Override
            public void onStartTrackingTouch(Slider s) {
            }

            @Override
            public void onStopTrackingTouch(Slider s) {
                pm.setSpeed(speed.getValue(), pitch.getValue());
                onChange.run();
            }
        };
        speed.addOnChangeListener((s, v, u) -> label.run());
        pitch.addOnChangeListener((s, v, u) -> label.run());
        speed.addOnSliderTouchListener(commit);
        pitch.addOnSliderTouchListener(commit);
        MaterialButton reset = button(a, "Đặt lại mặc định", true);
        reset.setOnClickListener(v -> {
            speed.setValue(1f);
            pitch.setValue(1f);
            pm.setSpeed(1f, 1f);
            label.run();
            onChange.run();
        });
        col.addView(buttonRow(a, reset));
        show(a, col, true);
    }

    // ------------------------------------------------------------------ equalizer

    public static void equalizer(MainActivity a, Runnable onChange) {
        AudioFx fx = PlaybackManager.get().fx();
        LinearLayout col = column(a);
        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView h = heading(a, "Bộ cân bằng");
        head.addView(h, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        MaterialSwitch sw = new MaterialSwitch(a);
        sw.setChecked(fx.enabled());
        LinearLayout.LayoutParams swlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        swlp.setMarginEnd(Ui.dp(a, 20));
        head.addView(sw, swlp);
        col.addView(head);
        if (!fx.available()) {
            col.addView(note(a, "Hãy phát một bài hát để kích hoạt hiệu ứng âm thanh trên thiết bị."));
        }

        EqView eq = new EqView(a, null);
        int n = fx.bands();
        String[] labels = new String[n];
        int[] levels = new int[n];
        for (int i = 0; i < n; i++) {
            int f = fx.centerFreq(i);
            labels[i] = f >= 1000 ? String.format(Locale.US, f % 1000 == 0 ? "%.0fk" : "%.1fk", f / 1000f) : String.valueOf(f);
            levels[i] = fx.bandLevel(i);
        }
        int[] range = fx.range();
        eq.setup(n, range[0], range[1], labels);
        eq.setColors(0xFFB8432F, Ui.accent(a));
        eq.setLevels(levels);
        eq.setEqEnabled(fx.enabled());
        FrameLayout glass = new FrameLayout(a);
        glass.setBackgroundResource(R.drawable.bg_dial);
        glass.setPadding(Ui.dp(a, 5), Ui.dp(a, 5), Ui.dp(a, 5), Ui.dp(a, 5));
        glass.addView(eq, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 220)));
        LinearLayout.LayoutParams eqlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        eqlp.setMargins(Ui.dp(a, 18), Ui.dp(a, 10), Ui.dp(a, 18), Ui.dp(a, 4));
        col.addView(glass, eqlp);

        ChipGroup g = chips(a, true);
        List<Chip> presetChips = new ArrayList<>();
        for (int i = 0; i < AudioFx.PRESET_NAMES.length; i++) {
            final int k = i;
            Chip ch = chip(a, AudioFx.PRESET_NAMES[i], true);
            ch.setChecked(fx.preset() == i);
            ch.setOnClickListener(v -> {
                if (!fx.enabled()) {
                    sw.setChecked(true);
                }
                fx.usePreset(k);
                int[] lv = new int[n];
                for (int b = 0; b < n; b++) lv[b] = fx.bandLevel(b);
                eq.setLevels(lv);
                onChange.run();
            });
            presetChips.add(ch);
            g.addView(ch);
        }
        col.addView(hscroll(a, g));
        eq.setListener((band, level) -> {
            fx.setBandLevel(band, level);
            for (Chip c : presetChips) c.setChecked(false);
        });

        col.addView(caption(a, "Tăng cường bass"));
        Slider bass = slider(a, 0, 1000, 10, fx.bassStrength());
        bass.addOnChangeListener((s, v, u) -> {
            if (u) fx.setBassStrength((int) v);
        });
        col.addView(bass);
        col.addView(caption(a, "Âm thanh vòm 3D"));
        Slider virt = slider(a, 0, 1000, 10, fx.virtStrength());
        virt.addOnChangeListener((s, v, u) -> {
            if (u) fx.setVirtStrength((int) v);
        });
        col.addView(virt);
        col.addView(caption(a, "Khuếch đại âm lượng"));
        Slider loud = slider(a, 0, 1200, 10, fx.loudness());
        loud.addOnChangeListener((s, v, u) -> {
            if (u) fx.setLoudness((int) v);
        });
        col.addView(loud);

        Runnable enable = () -> {
            boolean on = sw.isChecked();
            eq.setEqEnabled(on);
            bass.setEnabled(on);
            virt.setEnabled(on);
            loud.setEnabled(on);
            g.setAlpha(on ? 1f : 0.5f);
        };
        sw.setOnCheckedChangeListener((b, on) -> {
            fx.setEnabled(on);
            enable.run();
            onChange.run();
        });
        enable.run();
        show(a, col, true);
    }

    // ------------------------------------------------------------------ settings

    public static void settings(MainActivity a) {
        LibraryStore st = LibraryStore.get();
        LinearLayout col = column(a);
        col.addView(heading(a, "Cài đặt"));
        final BottomSheetDialog[] d = new BottomSheetDialog[1];

        col.addView(caption(a, "Màu chủ đạo"));
        LinearLayout swatches = new LinearLayout(a);
        swatches.setPadding(Ui.dp(a, 20), 0, Ui.dp(a, 20), Ui.dp(a, 6));
        for (int i = 0; i < App.ACCENT_COLORS.length; i++) {
            final int k = i;
            FrameLayout f = new FrameLayout(a);
            View dot = new View(a);
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.OVAL);
            gd.setColor(App.ACCENT_COLORS[i]);
            gd.setStroke(Ui.dp(a, st.accent() == i ? 4 : 3), st.accent() == i ? 0xFFF6EAD0 : 0xFFC9A45C);
            dot.setBackground(gd);
            dot.setElevation(Ui.dp(a, 3));
            f.addView(dot, new FrameLayout.LayoutParams(Ui.dp(a, 40), Ui.dp(a, 40), Gravity.CENTER));
            if (st.accent() == i) {
                ImageView ck = new ImageView(a);
                ck.setImageResource(R.drawable.ic_check);
                ck.setImageTintList(ColorStateList.valueOf(0xFF241C15));
                ck.setElevation(Ui.dp(a, 4));
                f.addView(ck, new FrameLayout.LayoutParams(Ui.dp(a, 20), Ui.dp(a, 20), Gravity.CENTER));
            }
            f.setContentDescription(App.ACCENT_NAMES[i] + (st.accent() == i ? ", đang dùng" : ""));
            f.setOnClickListener(v -> {
                if (st.accent() == k) return;
                st.setAccent(k);
                d[0].dismiss();
                a.applySettings(true);
            });
            swatches.addView(f, new LinearLayout.LayoutParams(0, Ui.dp(a, 52), 1));
        }
        col.addView(swatches);

        col.addView(caption(a, "Trình phát"));
        final int curStyle = Math.max(0, Math.min(3, st.artStyle()));
        action(col, R.drawable.ic_album, "Kiểu hiển thị trình phát", com.example.mp3.ui.view.ArtStage.NAMES[curStyle], () -> {
            int next = (curStyle + 1) % com.example.mp3.ui.view.ArtStage.COUNT;
            st.setArtStyle(next);
            a.applySettings(false);
            d[0].dismiss();
            toast(a, "Kiểu hiển thị: " + com.example.mp3.ui.view.ArtStage.NAMES[next]);
        });
        toggle(col, R.drawable.ic_vibrate, "Lắc điện thoại để chuyển bài", st.shakeToSkip(), on -> {
            st.setBool("shake", on);
            a.applySettings(false);
        });
        toggle(col, R.drawable.ic_wave, "Mờ dần khi phát / tạm dừng", st.fade(), on -> st.setBool("fade", on));
        toggle(col, R.drawable.ic_sparkle, "Hết hàng đợi thì tự phát tiếp bài hợp không khí", st.autoplay(),
                on -> st.setBool("autoplay", on));
        toggle(col, R.drawable.ic_fullscreen, "Giữ màn hình sáng ở trình phát", st.keepScreenOn(),
                on -> st.setBool("screenOn", on));

        col.addView(caption(a, "Sóng trực tuyến"));
        toggle(col, R.drawable.ic_note, "Tự tìm lời bài hát trên mạng (LRCLIB)", st.autoLyrics(),
                on -> st.setBool("autoLyrics", on));
        action(col, R.drawable.ic_wave, "Mở Sóng", "Đài phát thanh và nhạc trực tuyến", () -> {
            d[0].dismiss();
            a.openOnline(null);
        });

        col.addView(caption(a, "Thư viện"));
        toggle(col, R.drawable.ic_sparkle, "Hiện bài hát demo", st.showDemo(), on -> {
            st.setBool("demo", on);
            MusicRepository.get().load();
        });
        action(col, R.drawable.ic_clock, "Bỏ qua bài ngắn hơn", st.minDurationSec() + " giây", () -> {
            int[] opts = {0, 10, 20, 30, 60};
            String[] labels = {"Không bỏ qua", "10 giây", "20 giây", "30 giây", "60 giây"};
            dress(new MaterialAlertDialogBuilder(a).setTitle("Bỏ qua bài ngắn hơn")
                    .setItems(labels, (dlg, w) -> {
                        st.setMinDurationSec(opts[w]);
                        MusicRepository.get().load();
                        d[0].dismiss();
                    }).show());
        });
        action(col, R.drawable.ic_upload, "Thêm nhạc (tải lên)", null, () -> {
            d[0].dismiss();
            addMusic(a);
        });
        action(col, R.drawable.ic_refresh, "Quét lại thư viện nhạc", null, () -> {
            if (!MusicRepository.hasPermission(a)) a.requestMusicPermission();
            else MusicRepository.get().load();
            toast(a, "Đang quét thư viện…");
            d[0].dismiss();
        });
        action(col, R.drawable.ic_backup, "Sao lưu thư viện", "Yêu thích, playlist, thống kê & cài đặt", () -> {
            d[0].dismiss();
            a.backupLibrary();
        });
        action(col, R.drawable.ic_restore, "Khôi phục từ bản sao lưu", null, () -> {
            d[0].dismiss();
            confirm(a, "Khôi phục thư viện?", "Dữ liệu hiện tại (yêu thích, playlist, thống kê) sẽ được thay bằng bản sao lưu.",
                    "Chọn tệp", a::restoreLibrary);
        });
        action(col, R.drawable.ic_delete, "Xoá lịch sử & thống kê", null, () ->
                confirm(a, "Xoá thống kê?", "Toàn bộ lượt nghe, lịch sử và thời gian nghe sẽ bị xoá.", "Xoá", () -> {
                    st.clearStats();
                    toast(a, "Đã xoá thống kê");
                    d[0].dismiss();
                }));
        action(col, R.drawable.ic_history, "Xoá lịch sử tìm kiếm", null, () -> {
            st.clearSearches();
            toast(a, "Đã xoá lịch sử tìm kiếm");
        });
        TextView about = note(a, "Aurora Music 1.1 · Phòng nghe xưa\nĐài: Radio Browser · Nhạc mở: Audius · Lời: LRCLIB");
        about.setGravity(Gravity.CENTER);
        about.setPadding(0, Ui.dp(a, 20), 0, 0);
        col.addView(about);
        d[0] = show(a, col, true);
    }

    /** Dialogs get the same dark plate with a brass rim as the sheets. */
    public static androidx.appcompat.app.AlertDialog dress(androidx.appcompat.app.AlertDialog d) {
        if (d != null && d.getWindow() != null) {
            d.getWindow().setBackgroundDrawableResource(R.drawable.bg_dialog);
        }
        return d;
    }

    static void toast(Context c, String s) {
        Toast.makeText(c, s, Toast.LENGTH_SHORT).show();
    }
}
