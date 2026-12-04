package com.example.mp3;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentTransaction;

import com.example.mp3.data.LibraryStore;
import com.example.mp3.data.MusicImporter;
import com.example.mp3.data.MusicRepository;
import com.example.mp3.data.Sources;
import com.example.mp3.model.Song;
import com.example.mp3.player.PlaybackManager;
import com.example.mp3.player.ShakeDetector;
import com.example.mp3.ui.DetailFragment;
import com.example.mp3.ui.HomeFragment;
import com.example.mp3.ui.LibraryFragment;
import com.example.mp3.ui.NowPlayingController;
import com.example.mp3.ui.SearchFragment;
import com.example.mp3.ui.Sheets;
import com.example.mp3.ui.StatsFragment;
import com.example.mp3.ui.view.HeartView;
import com.example.mp3.ui.view.MiniVinylView;
import com.example.mp3.ui.view.PlayPauseView;
import com.example.mp3.util.ArtLoader;
import com.example.mp3.util.ColorUtil;
import com.example.mp3.util.Ui;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends AppCompatActivity implements PlaybackManager.Listener {

    public static final String EXTRA_OPEN_PLAYER = "open_player";

    private static final String[] TAB_TAGS = {"home", "search", "library", "stats", "online"};
    /** Piano keys for the tabs, in tab order (home, search, library, stats, online). */
    private static final int[] KEY_IDS = {R.id.key_home, R.id.key_search, R.id.key_library, R.id.key_stats,
            R.id.key_online};
    public static final int TAB_ONLINE = 4;

    private View nav;
    private final TextView[] keys = new TextView[KEY_IDS.length];
    private MiniVinylView miniVinyl;
    private View bottomArea, mini, miniProgress, miniBg;
    private ImageView miniArt;
    private TextView miniTitle, miniArtist;
    private PlayPauseView miniPlay;
    private HeartView miniHeart;
    private NowPlayingController player;
    private ShakeDetector shake;
    private int currentTab = 0;
    private long boundSongId = Long.MIN_VALUE;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable repoListener = this::onLibraryLoaded;
    private final Runnable storeListener = this::bindMiniHeart;

    private final ActivityResultLauncher<String[]> permLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), r -> {
                MusicRepository.get().load();
            });

    private final ActivityResultLauncher<String[]> musicPicker =
            registerForActivityResult(new ActivityResultContracts.OpenMultipleDocuments(), uris -> {
                if (uris != null && !uris.isEmpty()) importMusic(uris);
            });

    private final ActivityResultLauncher<String> backupSaver =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("application/json"), uri -> {
                if (uri == null) return;
                try {
                    com.example.mp3.data.Backup.write(this, uri);
                    Toast.makeText(this, "Đã sao lưu thư viện", Toast.LENGTH_SHORT).show();
                } catch (Exception e) {
                    Toast.makeText(this, "Sao lưu thất bại", Toast.LENGTH_SHORT).show();
                }
            });

    private final ActivityResultLauncher<String[]> backupOpener =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri == null) return;
                try {
                    int n = com.example.mp3.data.Backup.read(this, uri);
                    applySettings(true);
                    Toast.makeText(this, "Đã khôi phục thư viện (" + n + " bài khớp)", Toast.LENGTH_LONG).show();
                } catch (Exception e) {
                    Toast.makeText(this, "Tệp sao lưu không hợp lệ", Toast.LENGTH_SHORT).show();
                }
            });

    public void backupLibrary() {
        String day = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date());
        backupSaver.launch("aurora-music-backup-" + day + ".json");
    }

    public void restoreLibrary() {
        backupOpener.launch(new String[]{"application/json", "application/octet-stream", "text/plain"});
    }

    private Song pendingDelete;
    private final ActivityResultLauncher<androidx.activity.result.IntentSenderRequest> deleteLauncher =
            registerForActivityResult(new ActivityResultContracts.StartIntentSenderForResult(), r -> {
                if (r.getResultCode() == RESULT_OK) onSongDeleted();
                else pendingDelete = null;
            });

    public static MainActivity of(Fragment f) {
        return (MainActivity) f.requireActivity();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        migrateToVintageTheme();
        getTheme().applyStyle(App.ACCENTS[Math.min(LibraryStore.get().accent(), App.ACCENTS.length - 1)], true);
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this,
                androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
                androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT));
        setContentView(R.layout.activity_main);

        nav = findViewById(R.id.nav);
        bottomArea = findViewById(R.id.bottom_area);
        mini = findViewById(R.id.mini);
        miniProgress = findViewById(R.id.mini_progress);
        miniBg = findViewById(R.id.mini_bg);
        miniArt = findViewById(R.id.mini_art);
        miniTitle = findViewById(R.id.mini_title);
        miniArtist = findViewById(R.id.mini_artist);
        miniPlay = findViewById(R.id.mini_play);
        miniHeart = findViewById(R.id.mini_heart);
        miniVinyl = findViewById(R.id.mini_vinyl);
        miniPlay.setDrawCircle(false);
        miniPlay.setColors(0, 0xFFF6EAD0);
        miniHeart.setColors(Ui.accent(this), 0xFFF6EAD0);

        View scrim = findViewById(R.id.status_scrim);
        ViewCompat.setOnApplyWindowInsetsListener(scrim, (v, insets) -> {
            Insets i = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            android.view.ViewGroup.LayoutParams lp = v.getLayoutParams();
            int want = i.top + Ui.dp(this, 14);
            if (lp.height != want) {
                lp.height = want;
                v.setLayoutParams(lp);
            }
            return insets;
        });
        final int areaTop = bottomArea.getPaddingTop();
        ViewCompat.setOnApplyWindowInsetsListener(bottomArea, (v, insets) -> {
            Insets i = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(0, areaTop, 0, i.bottom);
            return insets;
        });

        player = new NowPlayingController(this, findViewById(R.id.now_playing));

        setupTabs(savedInstanceState);
        setupMini();
        setupBack();

        MusicRepository.get().addListener(repoListener);
        LibraryStore.get().addListener(storeListener);
        PlaybackManager.get().addListener(this);
        shake = new ShakeDetector(this, () -> {
            if (PlaybackManager.get().current() != null) {
                Ui.vibrate(this, 40);
                PlaybackManager.get().next();
                Toast.makeText(this, "Lắc → Bài tiếp theo", Toast.LENGTH_SHORT).show();
            }
        });

        if (!MusicRepository.get().isLoaded()) {
            if (!MusicRepository.hasPermission(this)) requestMusicPermission();
            else MusicRepository.get().load();
        } else {
            onLibraryLoaded();
        }
        bindMini(true);
        handleIntent(getIntent());
    }

    // ------------------------------------------------------------------ tabs & navigation

    private void setupTabs(Bundle state) {
        FragmentManager fm = getSupportFragmentManager();
        if (state == null) {
            FragmentTransaction t = fm.beginTransaction();
            Fragment[] fs = {new HomeFragment(), new SearchFragment(), new LibraryFragment(), new StatsFragment(),
                    new com.example.mp3.ui.OnlineFragment()};
            for (int i = 0; i < fs.length; i++) {
                t.add(R.id.content, fs[i], TAB_TAGS[i]);
                if (i != 0) t.hide(fs[i]);
            }
            t.commitNow();
        } else {
            currentTab = state.getInt("tab", 0);
            // a tab added in a newer version is missing from an older saved state
            FragmentTransaction t = null;
            for (int i = 0; i < TAB_TAGS.length; i++) {
                if (fm.findFragmentByTag(TAB_TAGS[i]) != null) continue;
                if (t == null) t = fm.beginTransaction();
                Fragment f = i == TAB_ONLINE ? new com.example.mp3.ui.OnlineFragment() : null;
                if (f == null) continue;
                t.add(R.id.content, f, TAB_TAGS[i]);
                if (i != currentTab) t.hide(f);
            }
            if (t != null) t.commitNow();
        }
        for (int i = 0; i < KEY_IDS.length; i++) {
            final int k = i;
            keys[i] = findViewById(KEY_IDS[i]);
            keys[i].setOnClickListener(v -> {
                Ui.haptic(v);
                if (k == currentTab) {
                    FragmentManager f = getSupportFragmentManager();
                    if (f.getBackStackEntryCount() > 0) {
                        f.popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE);
                    } else {
                        Fragment tab = f.findFragmentByTag(TAB_TAGS[currentTab]);
                        if (tab instanceof Scrollable) ((Scrollable) tab).scrollToTop();
                    }
                } else {
                    showTab(k);
                }
            });
        }
        markKeys();
    }

    /** The key of the open tab stays pressed down, like a radio band selector. */
    private void markKeys() {
        for (int i = 0; i < keys.length; i++) {
            if (keys[i] == null) continue;
            boolean on = i == currentTab;
            keys[i].setSelected(on);
            keys[i].setTypeface(com.example.mp3.util.Fonts.label(this, on));
            keys[i].setContentDescription(keys[i].getText() + (on ? ", đang mở" : ""));
        }
    }

    /** One-time switch of stored look settings to the "Phòng nghe xưa" theme. */
    private void migrateToVintageTheme() {
        android.content.SharedPreferences sp = LibraryStore.get().prefs();
        if (sp.getBoolean("themeVintage", false)) return;
        LibraryStore.get().setAccent(0);
        LibraryStore.get().setArtStyle(0);
        sp.edit().putBoolean("themeVintage", true).apply();
    }

    /** Implemented by tabs that can scroll back to the top on reselect. */
    public interface Scrollable {
        void scrollToTop();
    }

    private void showTab(int i) {
        FragmentManager fm = getSupportFragmentManager();
        if (fm.getBackStackEntryCount() > 0) fm.popBackStackImmediate(null, FragmentManager.POP_BACK_STACK_INCLUSIVE);
        FragmentTransaction t = fm.beginTransaction().setCustomAnimations(R.anim.fade_in, R.anim.fade_out);
        for (int k = 0; k < TAB_TAGS.length; k++) {
            Fragment f = fm.findFragmentByTag(TAB_TAGS[k]);
            if (f == null) continue;
            if (k == i) t.show(f);
            else t.hide(f);
        }
        t.commit();
        currentTab = i;
        markKeys();
    }

    public void selectTab(int i) {
        if (i != currentTab) showTab(i);
    }

    /** Switches to the "Sóng" tab, optionally searching the internet for {@code q}. */
    public void openOnline(String q) {
        if (player.isOpen()) player.close();
        selectTab(TAB_ONLINE);
        Fragment f = getSupportFragmentManager().findFragmentByTag(TAB_TAGS[TAB_ONLINE]);
        if (q != null && f instanceof com.example.mp3.ui.OnlineFragment) {
            ((com.example.mp3.ui.OnlineFragment) f).search(q);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", currentTab);
    }

    /** Opens a collection screen (album, artist, playlist, mix...). */
    public void openSource(int type, String key) {
        if (player.isOpen()) player.close();
        FragmentManager fm = getSupportFragmentManager();
        Fragment top = fm.findFragmentById(R.id.content);
        FragmentTransaction t = fm.beginTransaction()
                .setCustomAnimations(R.anim.enter_right, R.anim.exit_left, R.anim.enter_left, R.anim.exit_right);
        // hide whatever is visible now
        for (Fragment f : fm.getFragments()) if (f.isVisible()) t.hide(f);
        t.add(R.id.content, DetailFragment.newInstance(type, key)).addToBackStack(null).commit();
    }

    public void openPlayer() {
        if (PlaybackManager.get().current() != null) player.open();
    }

    public void reloadLyrics() {
        player.reloadLyrics();
    }

    public void showOptions(Song s) {
        Sheets.songOptions(this, s);
    }

    // ------------------------------------------------------------------ add music ("upload")

    /** Opens the system picker (device storage, Downloads, Google Drive, …) for audio files. */
    public void pickMusicFiles() {
        try {
            musicPicker.launch(new String[]{"audio/*", "application/ogg"});
        } catch (Exception e) {
            Toast.makeText(this, "Không mở được trình chọn tệp", Toast.LENGTH_SHORT).show();
        }
    }

    public void importMusic(List<Uri> uris) {
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 24);
        box.setPadding(pad, Ui.dp(this, 8), pad, 0);
        TextView label = new TextView(this);
        label.setTextAppearance(R.style.Text_Sub);
        label.setText("Đang chuẩn bị…");
        label.setMaxLines(2);
        com.google.android.material.progressindicator.LinearProgressIndicator bar =
                new com.google.android.material.progressindicator.LinearProgressIndicator(this);
        bar.setMax(uris.size());
        bar.setTrackCornerRadius(Ui.dp(this, 4));
        bar.setTrackThickness(Ui.dp(this, 6));
        box.addView(label);
        android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(this, 14);
        box.addView(bar, lp);
        androidx.appcompat.app.AlertDialog dlg = new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Đang thêm " + uris.size() + " bài hát")
                .setView(box)
                .setCancelable(false)
                .show();
        Sheets.dress(dlg);
        MusicImporter.importUris(this, uris, new MusicImporter.Progress() {
            @Override
            public void onProgress(int done, int total, String name) {
                label.setText((done + 1) + "/" + total + " • " + name);
                bar.setProgressCompat(done, true);
            }

            @Override
            public void onFinished(int added, int skipped, int failed) {
                bar.setProgressCompat(uris.size(), true);
                if (!isFinishing()) dlg.dismiss();
                StringBuilder sb = new StringBuilder();
                if (added > 0) sb.append("Đã thêm ").append(added).append(" bài vào thư viện");
                if (skipped > 0) sb.append(sb.length() > 0 ? " • " : "").append(skipped).append(" bài đã có trong thư viện");
                if (failed > 0) sb.append(sb.length() > 0 ? " • " : "").append(failed).append(" tệp không phải nhạc");
                Toast.makeText(MainActivity.this, sb.length() > 0 ? sb.toString() : "Không có bài nào được thêm",
                        Toast.LENGTH_LONG).show();
                if (added > 0) h.postDelayed(() -> openSource(Sources.NEW, ""), 600);
            }
        });
    }

    /** Permanently deletes a song file (the system asks the user to confirm on Android 11+). */
    public void deleteSong(Song s) {
        if (s == null || s.isDemo() || s.uri == null) return;
        Uri u = Uri.parse(s.uri);
        pendingDelete = s;
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                android.app.PendingIntent pi = android.provider.MediaStore.createDeleteRequest(getContentResolver(),
                        java.util.Collections.singletonList(u));
                deleteLauncher.launch(new androidx.activity.result.IntentSenderRequest.Builder(pi.getIntentSender()).build());
                return;
            }
            if (getContentResolver().delete(u, null, null) > 0) onSongDeleted();
            else throw new SecurityException();
        } catch (Exception e) {
            if (Build.VERSION.SDK_INT >= 29 && e instanceof android.app.RecoverableSecurityException) {
                deleteLauncher.launch(new androidx.activity.result.IntentSenderRequest.Builder(
                        ((android.app.RecoverableSecurityException) e).getUserAction().getActionIntent().getIntentSender()).build());
                return;
            }
            pendingDelete = null;
            Toast.makeText(this, "Không xoá được tệp này", Toast.LENGTH_SHORT).show();
        }
    }

    private void onSongDeleted() {
        Song s = pendingDelete;
        pendingDelete = null;
        if (s == null) return;
        PlaybackManager pm = PlaybackManager.get();
        if (pm.current() != null && pm.current().id == s.id) pm.next();
        Toast.makeText(this, "Đã xoá \"" + s.title + "\"", Toast.LENGTH_SHORT).show();
        MusicRepository.get().load();
    }

    public void requestMusicPermission() {
        List<String> p = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 33) {
            p.add(Manifest.permission.READ_MEDIA_AUDIO);
            p.add(Manifest.permission.POST_NOTIFICATIONS);
        } else {
            p.add(Manifest.permission.READ_EXTERNAL_STORAGE);
        }
        permLauncher.launch(p.toArray(new String[0]));
    }

    private void setupBack() {
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (player.isOpen()) {
                    player.close();
                } else if (getSupportFragmentManager().getBackStackEntryCount() > 0) {
                    getSupportFragmentManager().popBackStack();
                } else if (currentTab != 0) {
                    selectTab(0);
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                    setEnabled(true);
                }
            }
        });
    }

    // ------------------------------------------------------------------ intents

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent i) {
        if (i == null) return;
        if (i.getBooleanExtra(EXTRA_OPEN_PLAYER, false)) {
            i.removeExtra(EXTRA_OPEN_PLAYER);
            h.postDelayed(this::openPlayer, 250);
        }
        if (Intent.ACTION_SEND.equals(i.getAction()) || Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())) {
            List<Uri> shared = new ArrayList<>();
            if (Intent.ACTION_SEND.equals(i.getAction())) {
                Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM);
                if (u != null) shared.add(u);
            } else {
                ArrayList<Uri> list = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if (list != null) shared.addAll(list);
            }
            i.setAction(null);
            if (!shared.isEmpty()) h.postDelayed(() -> importMusic(shared), 300);
            return;
        }
        if (Intent.ACTION_VIEW.equals(i.getAction()) && i.getData() != null) {
            Uri uri = i.getData();
            String name = "Tệp âm thanh";
            try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst()) name = c.getString(0);
            } catch (Exception ignored) {
                if (uri.getLastPathSegment() != null) name = uri.getLastPathSegment();
            }
            int dot = name.lastIndexOf('.');
            if (dot > 0) name = name.substring(0, dot);
            PlaybackManager.get().playUri(uri, name);
            i.setAction(null);
            h.postDelayed(this::openPlayer, 300);
        }
    }

    // ------------------------------------------------------------------ library

    private void onLibraryLoaded() {
        PlaybackManager.get().restore();
        bindMini(false);
    }

    // ------------------------------------------------------------------ mini player

    @SuppressLint("ClickableViewAccessibility")
    private void setupMini() {
        miniPlay.setOnClickListener(v -> {
            Ui.haptic(v);
            PlaybackManager.get().toggle();
        });
        findViewById(R.id.mini_next).setOnClickListener(v -> {
            Ui.bounce(v);
            PlaybackManager.get().next();
        });
        miniHeart.setOnClickListener(v -> {
            Song s = PlaybackManager.get().current();
            if (s == null) return;
            boolean liked = LibraryStore.get().toggleFavorite(s);
            miniHeart.setLiked(liked, true);
            Ui.haptic(v);
        });
        final int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        mini.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY;
            boolean dragging, vertical;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        dragging = false;
                        vertical = false;
                        v.animate().scaleX(0.98f).scaleY(0.98f).setDuration(100).start();
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                        if (!dragging && (Math.abs(dx) > slop || Math.abs(dy) > slop)) {
                            dragging = true;
                            vertical = Math.abs(dy) > Math.abs(dx);
                        }
                        if (dragging && !vertical) {
                            v.setTranslationX(dx);
                            v.setAlpha(1f - Math.min(0.6f, Math.abs(dx) / v.getWidth()));
                        } else if (dragging && dy < 0) {
                            v.setTranslationY(dy * 0.3f);
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP: {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(200).start();
                        float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                        if (!dragging) {
                            openPlayer();
                        } else if (vertical) {
                            v.animate().translationY(0).setDuration(200).start();
                            if (dy < -slop * 3) openPlayer();
                        } else if (Math.abs(dx) > v.getWidth() * 0.28f) {
                            final boolean next = dx < 0;
                            v.animate().translationX(next ? -v.getWidth() : v.getWidth()).alpha(0f)
                                    .setDuration(160).withEndAction(() -> {
                                        if (next) PlaybackManager.get().next();
                                        else PlaybackManager.get().previous();
                                        v.setTranslationX(next ? v.getWidth() * 0.5f : -v.getWidth() * 0.5f);
                                        v.animate().translationX(0).alpha(1f).setDuration(320)
                                                .setInterpolator(new DecelerateInterpolator()).start();
                                    }).start();
                        } else {
                            v.animate().translationX(0).alpha(1f).setDuration(300)
                                    .setInterpolator(new OvershootInterpolator()).start();
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_CANCEL:
                        v.animate().translationX(0).translationY(0).alpha(1f).scaleX(1f).scaleY(1f)
                                .setDuration(200).start();
                        return true;
                }
                return false;
            }
        });
    }

    private void bindMini(boolean immediate) {
        Song s = PlaybackManager.get().current();
        if (s == null) {
            mini.setVisibility(View.GONE);
            return;
        }
        if (mini.getVisibility() != View.VISIBLE) {
            mini.setVisibility(View.VISIBLE);
            if (!immediate) {
                mini.setTranslationY(Ui.dp(this, 80));
                mini.setAlpha(0f);
                mini.animate().translationY(0).alpha(1f).setDuration(450)
                        .setInterpolator(new OvershootInterpolator(1.1f)).start();
            }
        }
        if (s.id != boundSongId) {
            boundSongId = s.id;
            miniTitle.setText(s.title);
            miniArtist.setText(s.artist);
            miniArtist.setText(s.artist + (s.album == null || s.album.isEmpty() ? "" : " · " + s.album));
            ArtLoader.load(this, s, 160, (b, real) -> {
                if (PlaybackManager.get().current() != s) return;
                miniArt.setImageBitmap(b);
                miniArt.setVisibility(real ? View.VISIBLE : View.GONE);
                miniVinyl.setLabelColor(real ? 0xFFB8432F : ColorUtil.extract(b)[0]);
            });
        }
        miniPlay.setPlaying(PlaybackManager.get().isPlaying(), !immediate);
        miniVinyl.setPlaying(PlaybackManager.get().isPlaying());
        bindMiniHeart();
        startProgress();
    }

    private void bindMiniHeart() {
        Song s = PlaybackManager.get().current();
        if (s != null) miniHeart.setLiked(LibraryStore.get().isFavorite(s.id), false);
    }

    private final Runnable progressTick = new Runnable() {
        @Override
        public void run() {
            PlaybackManager pm = PlaybackManager.get();
            int d = pm.duration();
            miniProgress.setScaleX(d > 0 ? Math.min(1f, pm.position() / (float) d) : 0f);
            if (pm.isPlaying()) h.postDelayed(this, 500);
        }
    };

    private void startProgress() {
        h.removeCallbacks(progressTick);
        h.post(progressTick);
    }

    // ------------------------------------------------------------------ playback listener

    @Override
    public void onSongChanged(Song song) {
        bindMini(false);
    }

    @Override
    public void onPlayStateChanged(boolean playing) {
        bindMini(false);
    }

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onResume() {
        super.onResume();
        if (LibraryStore.get().shakeToSkip()) shake.start();
        player.onResume();
        startProgress();
    }

    @Override
    protected void onPause() {
        super.onPause();
        shake.stop();
        player.onPause();
        LibraryStore.get().flush();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        h.removeCallbacksAndMessages(null);
        MusicRepository.get().removeListener(repoListener);
        LibraryStore.get().removeListener(storeListener);
        PlaybackManager.get().removeListener(this);
        player.release();
    }

    /** Re-applies settings that need the activity recreated (e.g. accent colour). */
    public void applySettings(boolean recreate) {
        if (recreate) {
            recreate();
            return;
        }
        shake.stop();
        if (LibraryStore.get().shakeToSkip()) shake.start();
        player.applySettings();
    }
}
