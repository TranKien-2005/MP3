package com.example.mp3.ui;

import android.Manifest;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.view.GestureDetector;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.LinearSmoothScroller;
import androidx.recyclerview.widget.RecyclerView;

import com.example.mp3.MainActivity;
import com.example.mp3.R;
import com.example.mp3.data.LibraryStore;
import com.example.mp3.data.Lyrics;
import com.example.mp3.model.Song;
import com.example.mp3.player.PlaybackManager;
import com.example.mp3.ui.view.ArtStage;
import com.example.mp3.ui.view.ArtworkView;
import com.example.mp3.ui.view.HeartView;
import com.example.mp3.ui.view.PlayPauseView;
import com.example.mp3.ui.view.VisualizerView;
import com.example.mp3.util.ArtLoader;
import com.example.mp3.util.ColorUtil;
import com.example.mp3.util.Ui;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Drives the full-screen "Now Playing" panel. */
public class NowPlayingController implements PlaybackManager.Listener {

    private final MainActivity act;
    private final View root;
    private final ArtStage art;
    private final RecyclerView lyricsList;
    private final View lyricsEmpty, stage, lyricsImport;
    private final TextView lyricsMsg;
    private final VisualizerView viz;
    private final TextView title, artist, pos, dur, source, badge, speedBtn, abBtn, timerBtn, eqBtn, playCap, lyricsSide;
    private final HeartView heart;
    private final PlayPauseView play;
    private final View playKey, shuffleKey, repeatKey;
    private final ImageView shuffleBtn, repeatBtn;
    private final ImageView bigHeart;
    private boolean scrubbing;

    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final LyricsAdapter lyricsAdapter = new LyricsAdapter();
    private boolean open, resumed = true;
    private long boundId = Long.MIN_VALUE;
    private Lyrics lyrics;
    private long userScrolledAt;
    private int vibrant = 0xFFF5A524, secondary = 0xFFC9A45C;
    private ValueAnimator panelAnim;
    private final ActivityResultLauncher<String[]> lrcPicker;
    private final ActivityResultLauncher<String> micPermission;

    public NowPlayingController(MainActivity a, View root) {
        act = a;
        this.root = root;
        art = root.findViewById(R.id.np_art);
        stage = root.findViewById(R.id.np_stage);
        lyricsList = root.findViewById(R.id.np_lyrics);
        lyricsEmpty = root.findViewById(R.id.np_lyrics_empty);
        lyricsMsg = root.findViewById(R.id.np_lyrics_msg);
        lyricsImport = root.findViewById(R.id.np_lyrics_import);
        viz = root.findViewById(R.id.np_viz);
        title = root.findViewById(R.id.np_title);
        artist = root.findViewById(R.id.np_artist);
        pos = root.findViewById(R.id.np_pos);
        dur = root.findViewById(R.id.np_dur);
        source = root.findViewById(R.id.np_source);
        badge = root.findViewById(R.id.np_badge);
        heart = root.findViewById(R.id.np_heart);
        play = root.findViewById(R.id.np_play);
        playKey = root.findViewById(R.id.np_play_key);
        playCap = root.findViewById(R.id.np_play_cap);
        shuffleKey = root.findViewById(R.id.np_shuffle_key);
        repeatKey = root.findViewById(R.id.np_repeat_key);
        shuffleBtn = root.findViewById(R.id.np_shuffle);
        repeatBtn = root.findViewById(R.id.np_repeat);
        timerBtn = root.findViewById(R.id.np_timer);
        eqBtn = root.findViewById(R.id.np_eq);
        speedBtn = root.findViewById(R.id.np_speed);
        abBtn = root.findViewById(R.id.np_ab);
        lyricsSide = root.findViewById(R.id.np_lyrics_side);
        play.setDrawCircle(false);
        play.setColors(0, 0xFF241C15);
        heart.setColors(0xFFF5A524, 0xFFF6EAD0);

        // big heart for double-tap-to-like
        bigHeart = new ImageView(a);
        bigHeart.setImageResource(R.drawable.ic_heart);
        bigHeart.setImageTintList(ColorStateList.valueOf(0xFFF5A524));
        bigHeart.setAlpha(0f);
        int size = Ui.dp(a, 110);
        ((FrameLayout) stage).addView(bigHeart, new FrameLayout.LayoutParams(size, size, android.view.Gravity.CENTER));

        lrcPicker = a.registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
            Song s = PlaybackManager.get().current();
            if (uri == null || s == null) return;
            if (Lyrics.importFrom(act, s, uri)) {
                Toast.makeText(act, "Đã nhập lời bài hát", Toast.LENGTH_SHORT).show();
                loadLyrics(s);
            } else {
                Toast.makeText(act, "Tệp lời không hợp lệ", Toast.LENGTH_SHORT).show();
            }
        });
        micPermission = a.registerForActivityResult(new ActivityResultContracts.RequestPermission(), ok -> {
            LibraryStore.get().setBool("realViz", ok);
            attachViz();
            Toast.makeText(act, ok ? "Đã bật phổ âm thanh thật" : "Dùng hiệu ứng mô phỏng", Toast.LENGTH_SHORT).show();
        });

        View content = root.findViewById(R.id.np_content);
        ViewCompat.setOnApplyWindowInsetsListener(content, (v, insets) -> {
            Insets i = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(v.getPaddingLeft(), i.top, v.getPaddingRight(), i.bottom + Ui.dp(act, 8));
            return insets;
        });

        art.setStyle(LibraryStore.get().artStyle());
        art.setLevelSource(viz);
        art.setLive(false);
        setupLyrics();
        setupControls();
        setupGestures();
        PlaybackManager.get().addListener(this);
        bind(true);
    }

    public boolean isOpen() {
        return open;
    }

    // ------------------------------------------------------------------ open / close

    public void open() {
        if (open) return;
        open = true;
        bind(true);
        root.setVisibility(View.VISIBLE);
        float hgt = root.getHeight() > 0 ? root.getHeight() : act.getResources().getDisplayMetrics().heightPixels;
        animatePanel(root.getTranslationY() == 0 ? hgt : root.getTranslationY(), 0, 420, null);
        art.setLive(true);
        startTicker();
        if (LibraryStore.get().keepScreenOn()) act.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // stagger in the controls
        View content = root.findViewById(R.id.np_content);
        ViewGroup vg = (ViewGroup) content;
        for (int i = 0; i < vg.getChildCount(); i++) {
            View c = vg.getChildAt(i);
            c.setAlpha(0f);
            c.setTranslationY(Ui.dp(act, 24));
            c.animate().alpha(1f).translationY(0).setStartDelay(80 + i * 35L).setDuration(380)
                    .setInterpolator(new DecelerateInterpolator()).start();
        }
    }

    public void close() {
        if (!open) return;
        open = false;
        animatePanel(root.getTranslationY(), root.getHeight(), 320, () -> {
            root.setVisibility(View.INVISIBLE);
            art.setLive(false);
        });
        h.removeCallbacks(ticker);
        act.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void animatePanel(float from, float to, long ms, Runnable end) {
        if (panelAnim != null) panelAnim.cancel();
        panelAnim = ValueAnimator.ofFloat(from, to);
        panelAnim.setDuration(ms);
        panelAnim.setInterpolator(new DecelerateInterpolator(2f));
        panelAnim.addUpdateListener(v -> root.setTranslationY((float) v.getAnimatedValue()));
        if (end != null) {
            panelAnim.addListener(new android.animation.AnimatorListenerAdapter() {
                boolean cancelled;

                @Override
                public void onAnimationCancel(android.animation.Animator animation) {
                    cancelled = true;
                }

                @Override
                public void onAnimationEnd(android.animation.Animator animation) {
                    if (!cancelled) end.run();
                }
            });
        }
        panelAnim.start();
    }

    // ------------------------------------------------------------------ binding

    private void bind(boolean force) {
        PlaybackManager pm = PlaybackManager.get();
        Song s = pm.current();
        if (s == null) return;
        if (force || s.id != boundId) {
            boolean changed = s.id != boundId;
            boundId = s.id;
            title.setText(s.title);
            title.setSelected(true);
            artist.setText(s.artist);
            ((TextView) root.findViewById(R.id.np_seek_hint)).setText(s.live ? "Đài trực tiếp, không tua được" : "Kéo cần đọc để tua");
            source.setText((s.live ? "Đang phát sóng · " : "Đang quay · ")
                    + (pm.source().isEmpty() ? "Thư viện" : pm.source()));
            String album = s.album == null || s.album.isEmpty() ? "" : " — " + s.album;
            artist.setText(s.artist + album);
            if (changed) {
                ArtLoader.load(act, s, 800, (b, real) -> {
                    if (PlaybackManager.get().current() != s) return;
                    applyArt(b);
                });
                loadLyrics(s);
                if (open) {
                    View titles = root.findViewById(R.id.np_titles);
                    titles.setAlpha(0f);
                    titles.setTranslationX(Ui.dp(act, 30));
                    titles.animate().alpha(1f).translationX(0).setDuration(350).start();
                }
            }
        }
        heart.setLiked(LibraryStore.get().isFavorite(s.id), false);
        play.setPlaying(pm.isPlaying(), open);
        playKey.setSelected(pm.isPlaying());
        playCap.setText(pm.isPlaying() ? "Dừng" : "Phát");
        playKey.setContentDescription(pm.isPlaying() ? "Tạm dừng" : "Phát");
        art.setPlaying(pm.isPlaying());
        viz.setPlaying(pm.isPlaying());
        bindModes();
        updateProgress();
    }

    private void applyArt(Bitmap b) {
        art.setArt(b);
        int[] c = ColorUtil.extract(b);
        vibrant = c[0];
        secondary = c[1];
        art.setGlow(0x00000000);
        art.setColors(c[0], c[1]);
        viz.setColors(c[0], c[1]);
        bindModes();
    }

    private void bindModes() {
        PlaybackManager pm = PlaybackManager.get();
        // keys stay pressed while a mode is on, brass rims glow amber
        shuffleKey.setSelected(pm.shuffle());
        repeatKey.setSelected(pm.repeat() != PlaybackManager.REPEAT_OFF);
        repeatBtn.setImageResource(pm.repeat() == PlaybackManager.REPEAT_ONE ? R.drawable.ic_repeat_one : R.drawable.ic_repeat);
        shuffleKey.setContentDescription(pm.shuffle() ? "Trộn bài: bật" : "Trộn bài: tắt");
        String[] rep = {"Lặp lại: tắt", "Lặp lại tất cả", "Lặp lại một bài"};
        repeatKey.setContentDescription(rep[pm.repeat()]);
        timerBtn.setActivated(pm.sleepActive());
        eqBtn.setActivated(pm.fx().enabled());
        boolean speedOn = Math.abs(pm.speed() - 1f) > 0.01f || Math.abs(pm.pitch() - 1f) > 0.01f;
        speedBtn.setText(String.format(java.util.Locale.US, "%.2g×", pm.speed()).replace("1×", "1.0×"));
        speedBtn.setActivated(speedOn);
        int ab = pm.abState();
        abBtn.setText(ab == 0 ? "A–B" : ab == 1 ? "A–…" : "A⟲B");
        abBtn.setActivated(ab != 0);
        // badge (sleep timer countdown / A-B)
        String b = null;
        if (pm.sleepAfterSong()) b = "Tắt sau bài này";
        else if (pm.sleepRemaining() > 0) b = "Tắt sau " + Ui.time(pm.sleepRemaining());
        else if (ab == 2) b = "Lặp " + Ui.time(pm.abA()) + " → " + Ui.time(pm.abB());
        badge.setVisibility(b == null ? View.GONE : View.VISIBLE);
        if (b != null) badge.setText(b);
    }

    private void updateProgress() {
        PlaybackManager pm = PlaybackManager.get();
        int d = pm.duration(), p = pm.position();
        if (pm.isLive()) {
            // a broadcast has no end: show how long you have been tuned in
            pos.setText("Trực tiếp");
            dur.setText("· " + Ui.time(p));
            art.setProgress(0f);
            return;
        }
        if (!scrubbing) {
            pos.setText(Ui.time(p));
            art.setProgress(d > 0 ? p / (float) d : 0f);
        }
        dur.setText("/ " + Ui.time(d));
        if (lyrics != null && lyrics.synced) {
            int idx = lyrics.indexAt(p);
            if (idx != lyricsAdapter.current) {
                lyricsAdapter.setCurrent(idx);
                if (idx >= 0 && System.currentTimeMillis() - userScrolledAt > 3500) centerLyric(idx);
            }
        }
    }

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (!open) return;
            updateProgress();
            if (PlaybackManager.get().sleepActive() || PlaybackManager.get().abState() > 0) bindModes();
            h.postDelayed(this, 200);
        }
    };

    private void startTicker() {
        h.removeCallbacks(ticker);
        h.post(ticker);
    }

    // ------------------------------------------------------------------ controls

    private void setupControls() {
        root.findViewById(R.id.np_close).setOnClickListener(v -> close());
        playKey.setOnClickListener(v -> {
            Ui.haptic(v);
            PlaybackManager.get().toggle();
        });
        root.findViewById(R.id.np_next).setOnClickListener(v -> {
            Ui.haptic(v);
            PlaybackManager.get().next();
        });
        root.findViewById(R.id.np_prev).setOnClickListener(v -> {
            Ui.haptic(v);
            PlaybackManager.get().previous();
        });
        root.findViewById(R.id.np_next).setOnLongClickListener(v -> {
            PlaybackManager.get().seekBy(10000);
            Toast.makeText(act, "+10 giây", Toast.LENGTH_SHORT).show();
            return true;
        });
        root.findViewById(R.id.np_prev).setOnLongClickListener(v -> {
            PlaybackManager.get().seekBy(-10000);
            Toast.makeText(act, "-10 giây", Toast.LENGTH_SHORT).show();
            return true;
        });
        shuffleKey.setOnClickListener(v -> {
            Ui.haptic(v);
            PlaybackManager pm = PlaybackManager.get();
            pm.setShuffle(!pm.shuffle());
            Toast.makeText(act, pm.shuffle() ? "Đã bật trộn bài" : "Đã tắt trộn bài", Toast.LENGTH_SHORT).show();
        });
        repeatKey.setOnClickListener(v -> {
            Ui.haptic(v);
            PlaybackManager pm = PlaybackManager.get();
            pm.cycleRepeat();
            String[] m = {"Tắt lặp lại", "Lặp lại tất cả", "Lặp lại một bài"};
            Toast.makeText(act, m[pm.repeat()], Toast.LENGTH_SHORT).show();
        });
        heart.setOnClickListener(v -> toggleLike(false));
        art.setSeekListener(new ArtworkView.SeekListener() {
            @Override
            public void onScrub(float f) {
                scrubbing = true;
                pos.setText(Ui.time((long) (f * PlaybackManager.get().duration())));
            }

            @Override
            public void onSeek(float f) {
                scrubbing = false;
                Ui.haptic(art);
                PlaybackManager.get().seekTo((int) (f * PlaybackManager.get().duration()));
                userScrolledAt = 0;
            }
        });
        timerBtn.setOnClickListener(v -> Sheets.sleepTimer(act, this::bindModes));
        speedBtn.setOnClickListener(v -> Sheets.speed(act, this::bindModes));
        eqBtn.setOnClickListener(v -> Sheets.equalizer(act, this::bindModes));
        root.findViewById(R.id.np_queue).setOnClickListener(v -> Sheets.queue(act));
        abBtn.setOnClickListener(v -> {
            Ui.bounce(v);
            int st = PlaybackManager.get().cycleAB();
            String[] m = {"Đã tắt lặp đoạn", "Đã đặt điểm A, chạm lần nữa để đặt B", "Đang lặp đoạn A → B"};
            Toast.makeText(act, m[st], Toast.LENGTH_SHORT).show();
            bindModes();
        });
        root.findViewById(R.id.np_more).setOnClickListener(v -> {
            Song s = PlaybackManager.get().current();
            if (s != null) Sheets.playerOptions(act, s, this);
        });
        root.findViewById(R.id.np_lyrics_import).setOnClickListener(v -> importLyrics());
        artist.setOnClickListener(v -> {
            Song s = PlaybackManager.get().current();
            if (s != null && !s.isOnline()) act.openSource(com.example.mp3.data.Sources.ARTIST, s.artist);
        });
    }

    void toggleLike(boolean fromDoubleTap) {
        Song s = PlaybackManager.get().current();
        if (s == null) return;
        boolean liked;
        if (fromDoubleTap && LibraryStore.get().isFavorite(s.id)) liked = true;
        else liked = LibraryStore.get().toggleFavorite(s);
        heart.setLiked(liked, true);
        Ui.haptic(heart);
        if (fromDoubleTap) {
            bigHeart.animate().cancel();
            bigHeart.setScaleX(0.2f);
            bigHeart.setScaleY(0.2f);
            bigHeart.setAlpha(0.95f);
            bigHeart.setImageTintList(ColorStateList.valueOf(ColorUtil.blend(vibrant, 0xFFEC4899, 0.4f)));
            bigHeart.animate().scaleX(1.1f).scaleY(1.1f).setDuration(300).setInterpolator(new OvershootInterpolator(3f))
                    .withEndAction(() -> bigHeart.animate().alpha(0f).scaleX(1.4f).scaleY(1.4f)
                            .translationY(-Ui.dp(act, 40)).setStartDelay(250).setDuration(350)
                            .withEndAction(() -> bigHeart.setTranslationY(0)).start()).start();
        }
        if (!fromDoubleTap) {
            Toast.makeText(act, liked ? "Đã thêm vào Bài hát đã thích" : "Đã bỏ thích", Toast.LENGTH_SHORT).show();
        }
    }

    /** The lyric line being sung now (or the first line), for a lyric card; null without lyrics. */
    Lyrics.Line currentLine() {
        if (lyrics == null || lyrics.lines.isEmpty()) return null;
        int i = lyrics.synced ? lyrics.indexAt(PlaybackManager.get().position()) : -1;
        Lyrics.Line l = lyrics.lines.get(Math.max(0, i));
        if (l.text.equals("♪")) {
            for (Lyrics.Line x : lyrics.lines) if (!x.text.equals("♪")) return x;
        }
        return l;
    }

    void importLyrics() {
        lrcPicker.launch(new String[]{"*/*"});
    }

    void toggleArtStyle() {
        setArtStyle((art.getStyle() + 1) % ArtStage.COUNT);
    }

    void setArtStyle(int st) {
        LibraryStore.get().setArtStyle(st);
        Toast.makeText(act, "Kiểu hiển thị: " + ArtStage.NAMES[st], Toast.LENGTH_SHORT).show();
        art.animate().alpha(0f).scaleX(0.7f).scaleY(0.7f).setDuration(160).withEndAction(() -> {
            art.setStyle(st);
            art.setPlaying(PlaybackManager.get().isPlaying());
            art.setAlpha(0f);
            art.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(380)
                    .setInterpolator(new OvershootInterpolator(1.4f)).start();
        }).start();
    }

    void toggleRealVisualizer() {
        boolean want = !LibraryStore.get().realVisualizer();
        if (want && ContextCompat.checkSelfPermission(act, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            micPermission.launch(Manifest.permission.RECORD_AUDIO);
            return;
        }
        LibraryStore.get().setBool("realViz", want);
        attachViz();
        Toast.makeText(act, want ? "Phổ âm thanh thật: BẬT" : "Phổ âm thanh thật: TẮT", Toast.LENGTH_SHORT).show();
    }

    private void attachViz() {
        viz.attachSession(PlaybackManager.get().audioSessionId(), LibraryStore.get().realVisualizer());
        viz.setPlaying(PlaybackManager.get().isPlaying());
    }

    // ------------------------------------------------------------------ gestures

    @SuppressLint("ClickableViewAccessibility")
    private void setupGestures() {
        final GestureDetector taps = new GestureDetector(act, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDoubleTap(@NonNull MotionEvent e) {
                toggleLike(true);
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(@NonNull MotionEvent e) {
                if (art.poke()) Ui.haptic(art);
                return true;
            }

            @Override
            public void onLongPress(@NonNull MotionEvent e) {
                Ui.haptic(art);
                toggleArtStyle();
            }
        });
        final int slop = ViewConfiguration.get(act).getScaledTouchSlop();
        View.OnTouchListener drag = new View.OnTouchListener() {
            float dx0, dy0;
            int mode; // 0 undecided, 1 horizontal (art), 2 vertical (panel)

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                boolean isStage = v == stage;
                if (isStage) taps.onTouchEvent(e);
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        dx0 = e.getRawX();
                        dy0 = e.getRawY();
                        mode = 0;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float dx = e.getRawX() - dx0, dy = e.getRawY() - dy0;
                        if (mode == 0) {
                            if (Math.abs(dx) > slop * 1.5f && Math.abs(dx) > Math.abs(dy) && isStage) mode = 1;
                            else if (dy > slop * 1.5f && Math.abs(dy) > Math.abs(dx)) mode = 2;
                        }
                        if (mode == 1) {
                            art.setTranslationX(dx);
                            art.setRotation(dx / 40f);
                            art.setAlpha(1f - Math.min(0.7f, Math.abs(dx) / art.getWidth()));
                        } else if (mode == 2) {
                            root.setTranslationY(Math.max(0, dy));
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL: {
                        float dx = e.getRawX() - dx0, dy = e.getRawY() - dy0;
                        if (mode == 1) {
                            if (Math.abs(dx) > art.getWidth() * 0.25f) {
                                final boolean next = dx < 0;
                                art.animate().translationX(next ? -art.getWidth() : art.getWidth()).alpha(0f)
                                        .setDuration(170).withEndAction(() -> {
                                            if (next) PlaybackManager.get().next();
                                            else PlaybackManager.get().previous();
                                            art.setTranslationX(next ? art.getWidth() * 0.6f : -art.getWidth() * 0.6f);
                                            art.setRotation(0);
                                            art.animate().translationX(0).alpha(1f).setDuration(380)
                                                    .setInterpolator(new DecelerateInterpolator(2f)).start();
                                        }).start();
                            } else {
                                art.animate().translationX(0).rotation(0).alpha(1f).setDuration(300)
                                        .setInterpolator(new OvershootInterpolator()).start();
                            }
                        } else if (mode == 2) {
                            if (dy > root.getHeight() * 0.22f) close();
                            else animatePanel(root.getTranslationY(), 0, 260, null);
                        }
                        mode = 0;
                        return true;
                    }
                }
                return false;
            }
        };
        stage.setOnTouchListener(drag);
        root.findViewById(R.id.np_top).setOnTouchListener(drag);
    }

    // ------------------------------------------------------------------ lyrics

    private void setupLyrics() {
        LinearLayoutManager lm = new LinearLayoutManager(act);
        lyricsList.setLayoutManager(lm);
        lyricsList.setAdapter(lyricsAdapter);
        lyricsList.setItemAnimator(null);
        lyricsList.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView rv, int state) {
                if (state == RecyclerView.SCROLL_STATE_DRAGGING) userScrolledAt = System.currentTimeMillis();
            }
        });
        lyricsList.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int half = (b - t) / 2;
            if (lyricsList.getPaddingTop() != half - Ui.dp(act, 18)) {
                lyricsList.setPadding(0, half - Ui.dp(act, 18), 0, half);
            }
        });
    }

    public void reloadLyrics() {
        Song s = PlaybackManager.get().current();
        if (s != null) loadLyrics(s);
    }

    private void loadLyrics(Song s) {
        lyrics = null;
        lyricsAdapter.set(null);
        final android.content.Context app = act.getApplicationContext();
        io.execute(() -> {
            Lyrics l = Lyrics.load(app, s);
            boolean ask = l == null && LibraryStore.get().autoLyrics() && Lyrics.worthFetching(app, s)
                    && com.example.mp3.data.Online.connected(app);
            h.post(() -> {
                if (PlaybackManager.get().current() != s) return;
                lyrics = l;
                lyricsAdapter.set(l);
                showLyricsState(ask ? "Đang tìm lời trên LRCLIB…" : null);
            });
            if (!ask) return;
            Lyrics web = Lyrics.fetch(app, s);
            h.post(() -> {
                if (PlaybackManager.get().current() != s || lyrics != null) return;
                lyrics = web;
                lyricsAdapter.set(web);
                showLyricsState(null);
            });
        });
    }

    private void showLyricsState(String searching) {
        Song s = PlaybackManager.get().current();
        lyricsSide.setText(lyrics == null ? "" : (lyrics.synced ? lyrics.lines.size() + " dòng" : "Lời tĩnh")
                + (lyrics.fromWeb ? " · LRCLIB" : ""));
        if (lyrics == null) {
            boolean live = s != null && s.live;
            lyricsMsg.setText(searching != null ? searching
                    : live ? "Đài đang phát trực tiếp nên không có lời theo thời gian."
                    : "Bài này chưa có lời. Nhập tệp .lrc hoặc đặt tệp .lrc cùng tên cạnh bài hát.");
            lyricsImport.setVisibility(searching != null || live ? View.GONE : View.VISIBLE);
            lyricsList.setVisibility(View.GONE);
            lyricsEmpty.setVisibility(View.VISIBLE);
            lyricsEmpty.setAlpha(0f);
            lyricsEmpty.animate().alpha(1f).setDuration(250).start();
        } else {
            lyricsEmpty.setVisibility(View.GONE);
            lyricsList.setVisibility(View.VISIBLE);
            lyricsList.setAlpha(0f);
            lyricsList.animate().alpha(1f).setDuration(300).start();
            userScrolledAt = 0;
            lyricsAdapter.current = -2;
            updateProgress();
        }
    }

    private void centerLyric(int idx) {
        RecyclerView.LayoutManager lm = lyricsList.getLayoutManager();
        if (lm == null) return;
        LinearSmoothScroller sc = new LinearSmoothScroller(act) {
            @Override
            public int calculateDtToFit(int viewStart, int viewEnd, int boxStart, int boxEnd, int snapPreference) {
                return (boxStart + (boxEnd - boxStart) / 2) - (viewStart + (viewEnd - viewStart) / 2);
            }

            @Override
            protected float calculateSpeedPerPixel(android.util.DisplayMetrics dm) {
                return 90f / dm.densityDpi;
            }
        };
        sc.setTargetPosition(idx);
        lm.startSmoothScroll(sc);
    }

    private class LyricsAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        Lyrics data;
        int current = -1;

        @SuppressLint("NotifyDataSetChanged")
        void set(Lyrics l) {
            data = l;
            current = -1;
            notifyDataSetChanged();
        }

        void setCurrent(int i) {
            int old = current;
            current = i;
            if (old >= 0 && old < getItemCount()) notifyItemChanged(old);
            if (i >= 0) notifyItemChanged(i);
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup p, int t) {
            return new RecyclerView.ViewHolder(LayoutInflater.from(p.getContext()).inflate(R.layout.item_lyric, p, false)) {
            };
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder vh, int position) {
            View row = vh.itemView;
            TextView time = row.findViewById(R.id.lyric_time);
            TextView tv = row.findViewById(R.id.lyric_text);
            View dot = row.findViewById(R.id.lyric_dot);
            View spine = row.findViewById(R.id.lyric_spine);
            Lyrics.Line line = data.lines.get(position);
            tv.setText(line.text);
            boolean synced = data.synced;
            boolean cur = synced && position == current;
            boolean past = synced && current >= 0 && position < current;
            time.setVisibility(synced ? View.VISIBLE : View.GONE);
            dot.setVisibility(synced ? View.VISIBLE : View.GONE);
            spine.setVisibility(synced ? View.VISIBLE : View.GONE);
            if (synced) time.setText(Ui.time(Math.max(0, line.time)));
            time.setTextColor(cur ? 0xFFB8432F : 0xFF6A5A48);
            spine.setBackgroundColor(past || cur ? 0xFFF5A524 : 0x59241C15);
            dot.setBackgroundResource(past || cur ? R.drawable.dot_amber : R.drawable.dot_paper);
            int ds = Ui.dp(act, cur ? 13 : 9);
            dot.getLayoutParams().width = ds;
            dot.getLayoutParams().height = ds;
            dot.requestLayout();
            tv.setTypeface(cur ? com.example.mp3.util.Fonts.display(act, true) : com.example.mp3.util.Fonts.body(act, false));
            tv.setTextSize(cur ? 19 : 14);
            tv.setTextColor(!synced ? 0xFF241C15 : cur ? 0xFF241C15 : past ? 0xFF8A7A66 : 0xFF3D3229);
            row.setContentDescription(synced ? "Tua tới " + Ui.time(line.time) + ": " + line.text : line.text);
            row.setOnClickListener(v -> {
                if (synced) {
                    PlaybackManager.get().seekTo((int) line.time);
                    userScrolledAt = 0;
                    if (!PlaybackManager.get().isPlaying()) PlaybackManager.get().play();
                }
            });
            row.setOnLongClickListener(v -> {
                Song s = PlaybackManager.get().current();
                if (s == null || line.text.equals("♪")) return false;
                Ui.haptic(v);
                com.example.mp3.util.LyricCard.share(act, s, line.text, synced ? line.time : -1);
                return true;
            });
        }

        @Override
        public int getItemCount() {
            return data == null ? 0 : data.lines.size();
        }
    }

    // ------------------------------------------------------------------ listener / lifecycle

    @Override
    public void onSongChanged(Song song) {
        bind(false);
        attachViz();
    }

    @Override
    public void onPlayStateChanged(boolean playing) {
        bind(false);
        if (playing) attachViz();
        if (open) startTicker();
    }

    @Override
    public void onModesChanged() {
        bindModes();
    }

    @Override
    public void onQueueChanged() {
        Song s = PlaybackManager.get().current();
        if (s == null) return;
        String src = PlaybackManager.get().source();
        source.setText((s.live ? "Đang phát sóng · " : "Đang quay · ") + (src.isEmpty() ? "Thư viện" : src));
    }

    public void applySettings() {
        art.setStyle(LibraryStore.get().artStyle());
        art.setPlaying(PlaybackManager.get().isPlaying());
        attachViz();
    }

    public void onResume() {
        resumed = true;
        if (open) {
            art.setLive(true);
            startTicker();
            bind(true);
        }
    }

    public void onPause() {
        resumed = false;
        art.setLive(false);
        h.removeCallbacks(ticker);
    }

    public void release() {
        PlaybackManager.get().removeListener(this);
        h.removeCallbacksAndMessages(null);
        io.shutdown();
    }
}
