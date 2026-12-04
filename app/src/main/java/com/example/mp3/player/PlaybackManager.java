package com.example.mp3.player;

import android.animation.ValueAnimator;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.widget.Toast;

import androidx.core.content.ContextCompat;

import com.example.mp3.data.Discover;
import com.example.mp3.data.LibraryStore;
import com.example.mp3.data.MusicRepository;
import com.example.mp3.data.Online;
import com.example.mp3.model.Song;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Single source of truth for playback: queue, modes, timers, effects and statistics.
 * Lives in the application process; {@link MusicService} mirrors it into a notification.
 */
public final class PlaybackManager implements MediaPlayer.OnPreparedListener,
        MediaPlayer.OnCompletionListener, MediaPlayer.OnErrorListener,
        AudioManager.OnAudioFocusChangeListener {

    public static final int REPEAT_OFF = 0, REPEAT_ALL = 1, REPEAT_ONE = 2;

    public interface Listener {
        default void onSongChanged(Song song) {
        }

        default void onPlayStateChanged(boolean playing) {
        }

        default void onQueueChanged() {
        }

        default void onModesChanged() {
        }
    }

    private static PlaybackManager sInstance;

    public static PlaybackManager get() {
        return sInstance;
    }

    public static void init(Context c) {
        sInstance = new PlaybackManager(c.getApplicationContext());
    }

    private final Context ctx;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final AudioManager am;
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final Random random = new Random();

    private MediaPlayer mp;
    private boolean prepared, preparing, playing, playWhenReady;
    private int pendingSeek;
    private final List<Song> queue = new ArrayList<>();
    private List<Song> unshuffled;
    private int index = -1;
    private boolean shuffle;
    private int repeat = REPEAT_OFF;
    private float speed = 1f, pitch = 1f;
    private String source = "";

    private float volume = 1f, duck = 1f, sleepFade = 1f;
    private ValueAnimator fadeAnim;
    private AudioFocusRequest focusRequest;
    private boolean resumeOnFocus;
    private boolean noisyRegistered;

    private long sleepAt;
    private boolean sleepAfterSong;
    private int abA = -1, abB = -1;

    private int secondsThisSong;
    private boolean counted;
    /** Re-tunes left for a live station whose stream dropped. */
    private int liveRetries;
    /** Waiting for more songs from the internet after the queue ran out. */
    private boolean extending;
    private android.net.wifi.WifiManager.WifiLock wifiLock;
    private long lastTick;
    private int saveCounter;

    private final AudioFx fx;

    private PlaybackManager(Context c) {
        ctx = c;
        am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        fx = new AudioFx(c);
        shuffle = LibraryStore.get().prefs().getBoolean("shuffle", false);
        repeat = LibraryStore.get().prefs().getInt("repeat", REPEAT_OFF);
        speed = LibraryStore.get().prefs().getFloat("speed", 1f);
        pitch = LibraryStore.get().prefs().getFloat("pitch", 1f);
    }

    public void addListener(Listener l) {
        listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    // ------------------------------------------------------------------ state

    public Song current() {
        return index >= 0 && index < queue.size() ? queue.get(index) : null;
    }

    public boolean isPlaying() {
        return playing;
    }

    public List<Song> queue() {
        return queue;
    }

    public int index() {
        return index;
    }

    public boolean shuffle() {
        return shuffle;
    }

    public int repeat() {
        return repeat;
    }

    public float speed() {
        return speed;
    }

    public float pitch() {
        return pitch;
    }

    public String source() {
        return source;
    }

    public AudioFx fx() {
        return fx;
    }

    public int position() {
        if (mp != null && prepared) {
            try {
                return mp.getCurrentPosition();
            } catch (Exception ignored) {
            }
        }
        return Math.max(pendingSeek, 0);
    }

    public int duration() {
        if (mp != null && prepared) {
            try {
                int d = mp.getDuration();
                if (d > 0) return d;
            } catch (Exception ignored) {
            }
        }
        Song s = current();
        return s == null ? 0 : (int) s.duration;
    }

    public int audioSessionId() {
        return mp == null ? 0 : mp.getAudioSessionId();
    }

    // ------------------------------------------------------------------ queue control

    public void playQueue(List<Song> songs, int start, String sourceName) {
        playQueue(songs, start, sourceName, false);
    }

    public void playQueue(List<Song> songs, int start, String sourceName, boolean shuffleIt) {
        if (songs == null || songs.isEmpty()) return;
        queue.clear();
        queue.addAll(songs);
        source = sourceName == null ? "" : sourceName;
        if (shuffleIt) {
            shuffle = true;
            start = random.nextInt(songs.size());
        }
        index = Math.max(0, Math.min(start, queue.size() - 1));
        if (shuffle) applyShuffle();
        else unshuffled = null;
        notifyQueue();
        notifyModes();
        load(true, 0);
    }

    public void shuffleAll(List<Song> songs, String sourceName) {
        playQueue(songs, 0, sourceName, true);
    }

    private void applyShuffle() {
        Song cur = current();
        unshuffled = new ArrayList<>(queue);
        List<Song> rest = new ArrayList<>(queue);
        if (cur != null) rest.remove(cur);
        Collections.shuffle(rest, random);
        queue.clear();
        if (cur != null) queue.add(cur);
        queue.addAll(rest);
        index = cur == null ? -1 : 0;
    }

    public void setShuffle(boolean on) {
        if (on == shuffle) return;
        shuffle = on;
        if (on) applyShuffle();
        else if (unshuffled != null) {
            Song cur = current();
            queue.clear();
            queue.addAll(unshuffled);
            unshuffled = null;
            index = cur == null ? -1 : Math.max(0, queue.indexOf(cur));
        }
        LibraryStore.get().prefs().edit().putBoolean("shuffle", shuffle).apply();
        notifyQueue();
        notifyModes();
    }

    public void cycleRepeat() {
        repeat = (repeat + 1) % 3;
        LibraryStore.get().prefs().edit().putInt("repeat", repeat).apply();
        notifyModes();
    }

    public void playNext(Song s) {
        if (current() == null) {
            playQueue(Collections.singletonList(s), 0, "Hàng đợi");
            return;
        }
        int existing = queue.indexOf(s);
        if (existing == index) return;
        if (existing >= 0) {
            queue.remove(existing);
            if (existing < index) index--;
        }
        queue.add(index + 1, s);
        if (unshuffled != null && !unshuffled.contains(s)) unshuffled.add(s);
        notifyQueue();
    }

    public void addToQueue(Song s) {
        if (current() == null) {
            playQueue(Collections.singletonList(s), 0, "Hàng đợi");
            return;
        }
        queue.add(s);
        if (unshuffled != null) unshuffled.add(s);
        notifyQueue();
    }

    public void addAllToQueue(List<Song> songs) {
        if (current() == null) {
            playQueue(songs, 0, "Hàng đợi");
            return;
        }
        queue.addAll(songs);
        if (unshuffled != null) unshuffled.addAll(songs);
        notifyQueue();
    }

    public void removeAt(int pos) {
        if (pos < 0 || pos >= queue.size() || pos == index) return;
        Song s = queue.remove(pos);
        if (unshuffled != null) unshuffled.remove(s);
        if (pos < index) index--;
        notifyQueue();
    }

    public void move(int from, int to) {
        if (from == to || from < 0 || to < 0 || from >= queue.size() || to >= queue.size()) return;
        Song s = queue.remove(from);
        queue.add(to, s);
        if (from == index) index = to;
        else if (from < index && to >= index) index--;
        else if (from > index && to <= index) index++;
        notifyQueue();
    }

    /** Keeps the current song playing and replaces everything after it (e.g. "song radio"). */
    public void replaceUpcoming(List<Song> next, String sourceName) {
        Song cur = current();
        if (cur == null) {
            playQueue(next, 0, sourceName);
            return;
        }
        queue.clear();
        queue.add(cur);
        for (Song s : next) if (!s.equals(cur)) queue.add(s);
        index = 0;
        unshuffled = shuffle ? new ArrayList<>(queue) : null;
        source = sourceName == null ? "" : sourceName;
        notifyQueue();
        saveState();
    }

    public void clearUpcoming() {
        while (queue.size() > index + 1) queue.remove(queue.size() - 1);
        if (unshuffled != null) unshuffled = new ArrayList<>(queue);
        notifyQueue();
    }

    public void jumpTo(int pos) {
        if (pos < 0 || pos >= queue.size()) return;
        index = pos;
        load(true, 0);
    }

    /** Plays a single external file (e.g. opened from a file manager). */
    public void playUri(Uri uri, String title) {
        Song s = new Song(-1000 - Math.abs(uri.hashCode() % 100000), title, "Tệp ngoài", "Tệp ngoài",
                -1, 0, uri.toString(), null, System.currentTimeMillis(), 0, 0, "Tệp ngoài", null);
        playQueue(Collections.singletonList(s), 0, "Tệp được mở");
    }

    // ------------------------------------------------------------------ transport

    public void toggle() {
        if (playing) pause();
        else play();
    }

    public void play() {
        if (current() == null) {
            List<Song> all = MusicRepository.get().songs();
            if (!all.isEmpty()) shuffleAll(all, "Tất cả bài hát");
            return;
        }
        if (mp == null || (!prepared && !preparing)) {
            load(true, pendingSeek);
            return;
        }
        if (!prepared) {
            playWhenReady = true;
            playing = true;
            notifyState();
            return;
        }
        startInternal();
    }

    public void pause() {
        resumeOnFocus = false;
        pauseInternal(true);
    }

    public void next() {
        if (queue.isEmpty()) return;
        if (index < queue.size() - 1) index++;
        else index = 0;
        load(true, 0);
    }

    public void previous() {
        if (queue.isEmpty()) return;
        Song cur = current();
        if (position() > 4000 && cur != null && !cur.live) {
            seekTo(0);
            return;
        }
        if (index > 0) index--;
        else index = repeat == REPEAT_ALL ? queue.size() - 1 : 0;
        load(true, 0);
    }

    public boolean isLive() {
        Song s = current();
        return s != null && s.live;
    }

    public void seekTo(int ms) {
        if (isLive()) return; // a broadcast cannot be rewound
        if (mp != null && prepared) {
            try {
                mp.seekTo(ms);
            } catch (Exception ignored) {
            }
        } else pendingSeek = ms;
        if (abA >= 0 && abB >= 0 && (ms < abA || ms > abB)) clearAB();
        notifyState();
    }

    public void seekBy(int deltaMs) {
        seekTo(Math.max(0, Math.min(duration() - 500, position() + deltaMs)));
    }

    // ------------------------------------------------------------------ speed / pitch

    public void setSpeed(float speed, float pitch) {
        this.speed = speed;
        this.pitch = pitch;
        LibraryStore.get().prefs().edit().putFloat("speed", speed).putFloat("pitch", pitch).apply();
        if (playing) applyParams();
        notifyModes();
    }

    private void applyParams() {
        if (Build.VERSION.SDK_INT < 23 || mp == null || !prepared) return;
        try {
            PlaybackParams p = new PlaybackParams();
            p.setSpeed(speed);
            p.setPitch(pitch);
            mp.setPlaybackParams(p);
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------------ sleep timer & A-B

    public void setSleepTimer(int minutes) {
        sleepAfterSong = false;
        sleepAt = minutes <= 0 ? 0 : System.currentTimeMillis() + minutes * 60000L;
        sleepFade = 1f;
        applyVolume();
        notifyModes();
    }

    public void setSleepAfterSong() {
        sleepAt = 0;
        sleepAfterSong = true;
        notifyModes();
    }

    public void cancelSleep() {
        sleepAt = 0;
        sleepAfterSong = false;
        sleepFade = 1f;
        applyVolume();
        notifyModes();
    }

    public long sleepRemaining() {
        return sleepAt == 0 ? 0 : Math.max(0, sleepAt - System.currentTimeMillis());
    }

    public boolean sleepAfterSong() {
        return sleepAfterSong;
    }

    public boolean sleepActive() {
        return sleepAt > 0 || sleepAfterSong;
    }

    /** First tap sets A, second sets B, third clears. Returns the new state 0/1/2. */
    public int cycleAB() {
        int pos = position();
        if (abA < 0) abA = pos;
        else if (abB < 0 && pos > abA + 500) abB = pos;
        else clearAB();
        notifyModes();
        return abState();
    }

    public int abState() {
        return abA < 0 ? 0 : abB < 0 ? 1 : 2;
    }

    public int abA() {
        return abA;
    }

    public int abB() {
        return abB;
    }

    private void clearAB() {
        abA = -1;
        abB = -1;
    }

    // ------------------------------------------------------------------ internals

    private void load(boolean autoplay, int seek) {
        load(autoplay, seek, false);
    }

    private void load(boolean autoplay, int seek, boolean retune) {
        Song s = current();
        if (s == null) return;
        if (!retune) liveRetries = 2;
        extending = false;
        if (s.live) seek = 0;
        clearAB();
        cancelFade();
        prepared = false;
        playWhenReady = autoplay;
        pendingSeek = seek;
        secondsThisSong = 0;
        counted = false;
        if (mp == null) {
            mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            mp.setWakeMode(ctx, PowerManager.PARTIAL_WAKE_LOCK);
            mp.setOnPreparedListener(this);
            mp.setOnCompletionListener(this);
            mp.setOnErrorListener(this);
        } else {
            try {
                mp.reset();
            } catch (Exception ignored) {
            }
        }
        try {
            mp.setDataSource(ctx, Uri.parse(s.uri));
            preparing = true;
            mp.prepareAsync();
        } catch (Exception e) {
            preparing = false;
            onError(mp, 0, 0);
            return;
        }
        if (autoplay) {
            playing = true;
            ensureService();
            if (s.isOnline()) LibraryStore.get().rememberOnline(s);
            if (s.isTracked()) LibraryStore.get().onSongStarted(s.id);
            if (s.live && liveRetries == 2) Online.reportClick(s);
        }
        for (Listener l : listeners) l.onSongChanged(s);
        notifyState();
        saveState();
    }

    @Override
    public void onPrepared(MediaPlayer m) {
        prepared = true;
        preparing = false;
        fx.attach(m.getAudioSessionId());
        if (pendingSeek > 0 && !isLive()) {
            try {
                m.seekTo(pendingSeek);
            } catch (Exception ignored) {
            }
        }
        pendingSeek = 0;
        if (playWhenReady) startInternal();
        else notifyState();
    }

    private void startInternal() {
        if (!requestFocus()) {
            playing = false;
            notifyState();
            return;
        }
        try {
            boolean fade = LibraryStore.get().fade();
            volume = fade ? 0f : 1f;
            applyVolume();
            mp.start();
            applyParams();
            if (fade) fadeTo(1f, 400, null);
        } catch (Exception e) {
            return;
        }
        playing = true;
        playWhenReady = false;
        Song cur = current();
        if (cur != null && cur.isOnline()) holdWifi(true);
        else holdWifi(false);
        registerNoisy();
        ensureService();
        notifyState();
        startTicker();
    }

    private void pauseInternal(boolean fadeOut) {
        playWhenReady = false;
        holdWifi(false);
        if (!playing) return;
        playing = false;
        notifyState();
        saveState();
        LibraryStore.get().flush();
        if (mp == null || !prepared) return;
        if (fadeOut && LibraryStore.get().fade()) {
            fadeTo(0f, 250, () -> {
                try {
                    if (!playing) mp.pause();
                } catch (Exception ignored) {
                }
            });
        } else {
            cancelFade();
            try {
                mp.pause();
            } catch (Exception ignored) {
            }
        }
    }

    private void fadeTo(float target, long ms, Runnable end) {
        cancelFade();
        fadeAnim = ValueAnimator.ofFloat(volume, target);
        fadeAnim.setDuration(ms);
        fadeAnim.addUpdateListener(a -> {
            volume = (float) a.getAnimatedValue();
            applyVolume();
        });
        if (end != null) {
            fadeAnim.addListener(new android.animation.AnimatorListenerAdapter() {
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
        fadeAnim.start();
    }

    private void cancelFade() {
        if (fadeAnim != null) fadeAnim.cancel();
        fadeAnim = null;
    }

    private void applyVolume() {
        if (mp == null) return;
        float v = volume * duck * sleepFade;
        try {
            mp.setVolume(v, v);
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onCompletion(MediaPlayer m) {
        if (!prepared) return;
        if (isLive() && retune()) return;
        if (sleepAfterSong) {
            sleepAfterSong = false;
            playing = false;
            notifyModes();
            notifyState();
            return;
        }
        if (repeat == REPEAT_ONE) {
            m.seekTo(0);
            startInternal();
            return;
        }
        if (index < queue.size() - 1) {
            index++;
            load(true, 0);
        } else if (repeat == REPEAT_ALL) {
            index = 0;
            load(true, 0);
        } else if (LibraryStore.get().autoplay() && keepPlaying()) {
            // the queue grew with similar music
        } else {
            endOfQueue();
        }
    }

    private void endOfQueue() {
        playing = false;
        index = 0;
        load(false, 0);
        notifyState();
    }

    /**
     * Autoplay: when the queue runs out, carry on with music like the last song instead of
     * stopping. Local songs come from the library, online songs from the same genre on Audius.
     * Returns false when there is nothing to add.
     */
    private boolean keepPlaying() {
        Song last = current();
        if (last == null || last.live) return false;
        List<Long> ids = new ArrayList<>();
        for (Song q : queue) ids.add(q.id);
        if (last.isOnline()) {
            if (!Online.connected(ctx)) return false;
            extending = true;
            playing = false;
            notifyState();
            final int at = index;
            Online.moreLike(last, ids, (more, err) -> {
                if (!extending || index != at || current() != last) return;
                extending = false;
                if (more == null || more.isEmpty()) {
                    endOfQueue();
                    return;
                }
                appendAndAdvance(more);
            });
            return true;
        }
        List<Song> more = Discover.similarTo(last, 20, ids);
        if (more.isEmpty()) return false;
        appendAndAdvance(more);
        return true;
    }

    private void appendAndAdvance(List<Song> more) {
        queue.addAll(more);
        if (unshuffled != null) unshuffled.addAll(more);
        if (!source.startsWith("Tự phát tiếp")) source = "Tự phát tiếp · " + (source.isEmpty() ? "bài tương tự" : source);
        notifyQueue();
        index++;
        load(true, 0);
        Toast.makeText(ctx, "Hết hàng đợi · tự phát tiếp những bài hợp không khí", Toast.LENGTH_SHORT).show();
    }

    /** A live stream stopped (network hiccup): tune in again a couple of times. */
    private boolean retune() {
        if (liveRetries <= 0 || !playing) return false;
        liveRetries--;
        Toast.makeText(ctx, "Mất sóng, đang dò lại…", Toast.LENGTH_SHORT).show();
        final Song st = current();
        h.postDelayed(() -> {
            if (current() == st && playing) load(true, 0, true); // not if paused meanwhile
        }, 2000);
        return true;
    }

    private void holdWifi(boolean on) {
        try {
            if (on) {
                if (wifiLock == null) {
                    android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager)
                            ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                    if (wm == null) return;
                    //noinspection deprecation
                    wifiLock = wm.createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "aurora:stream");
                    wifiLock.setReferenceCounted(false);
                }
                if (!wifiLock.isHeld()) wifiLock.acquire();
            } else if (wifiLock != null && wifiLock.isHeld()) {
                wifiLock.release();
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    public boolean onError(MediaPlayer m, int what, int extra) {
        prepared = false;
        preparing = false;
        Song bad = current();
        if (bad != null && bad.live && playing && retune()) return true;
        String why = bad == null ? "" : bad.live ? "Không bắt được sóng đài " + bad.title
                : bad.isOnline() && !Online.connected(ctx) ? "Không có mạng để phát " + bad.title
                : "Không phát được: " + bad.title;
        Toast.makeText(ctx, why, Toast.LENGTH_SHORT).show();
        if (queue.size() > 1 && playing) {
            h.postDelayed(() -> {
                if (index < queue.size() - 1) {
                    index++;
                    load(true, 0);
                } else {
                    playing = false;
                    notifyState();
                }
            }, 600);
        } else {
            playing = false;
            notifyState();
        }
        return true;
    }

    // ------------------------------------------------------------------ ticker

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (!playing) return;
            int pos = position();
            // A-B loop
            if (abA >= 0 && abB > abA && pos >= abB) seekTo(abA);
            // sleep timer with gentle fade over the last 30s
            if (sleepAt > 0) {
                long left = sleepAt - System.currentTimeMillis();
                if (left <= 0) {
                    sleepAt = 0;
                    pauseInternal(false);
                    sleepFade = 1f;
                    applyVolume();
                    notifyModes();
                    return;
                }
                sleepFade = left < 30000 ? Math.max(0.05f, left / 30000f) : 1f;
                applyVolume();
            }
            // statistics, once per second
            long now = System.currentTimeMillis();
            if (now - lastTick >= 1000) {
                lastTick = now;
                Song s = current();
                if (s != null && prepared && s.isTracked()) {
                    LibraryStore.get().tickListen(s.id);
                    secondsThisSong++;
                    int need = (int) Math.min(30, Math.max(5, duration() / 2000));
                    if (!counted && secondsThisSong >= need) {
                        counted = true;
                        LibraryStore.get().countPlay(s.id);
                    }
                }
                if (++saveCounter % 10 == 0) saveState();
            }
            h.postDelayed(this, 250);
        }
    };

    private void startTicker() {
        h.removeCallbacks(ticker);
        lastTick = System.currentTimeMillis();
        h.post(ticker);
    }

    // ------------------------------------------------------------------ focus & noisy

    private boolean requestFocus() {
        int r;
        if (Build.VERSION.SDK_INT >= 26) {
            if (focusRequest == null) {
                focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                        .setOnAudioFocusChangeListener(this, h)
                        .setWillPauseWhenDucked(false)
                        .build();
            }
            r = am.requestAudioFocus(focusRequest);
        } else {
            //noinspection deprecation
            r = am.requestAudioFocus(this, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
        }
        return r == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }

    @Override
    public void onAudioFocusChange(int change) {
        switch (change) {
            case AudioManager.AUDIOFOCUS_LOSS:
                resumeOnFocus = false;
                pauseInternal(false);
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
                if (playing) {
                    pauseInternal(false);
                    resumeOnFocus = true;
                }
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK:
                duck = 0.25f;
                applyVolume();
                break;
            case AudioManager.AUDIOFOCUS_GAIN:
                duck = 1f;
                applyVolume();
                if (resumeOnFocus) {
                    resumeOnFocus = false;
                    play();
                }
                break;
        }
    }

    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(i.getAction())) pause();
        }
    };

    private void registerNoisy() {
        if (noisyRegistered) return;
        ContextCompat.registerReceiver(ctx, noisy,
                new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED);
        noisyRegistered = true;
    }

    private void ensureService() {
        MusicService.start(ctx);
    }

    // ------------------------------------------------------------------ persistence

    private void saveState() {
        Song s = current();
        if (s == null) return;
        JSONArray ids = new JSONArray();
        int max = Math.min(queue.size(), 500);
        for (int i = 0; i < max; i++) ids.put(queue.get(i).id);
        LibraryStore.get().prefs().edit()
                .putString("rq", ids.toString())
                .putInt("ri", Math.min(index, max - 1))
                .putInt("rp", position())
                .putString("rs", source)
                .apply();
    }

    /** Restores the last session (paused) once the library is loaded. */
    public void restore() {
        if (current() != null) return;
        try {
            JSONArray ids = new JSONArray(LibraryStore.get().prefs().getString("rq", "[]"));
            List<Song> songs = new ArrayList<>();
            for (int i = 0; i < ids.length(); i++) {
                Song s = MusicRepository.get().byId(ids.getLong(i));
                if (s != null) songs.add(s);
            }
            if (songs.isEmpty()) return;
            int idx = Math.min(LibraryStore.get().prefs().getInt("ri", 0), songs.size() - 1);
            queue.clear();
            queue.addAll(songs);
            index = Math.max(0, idx);
            source = LibraryStore.get().prefs().getString("rs", "");
            notifyQueue();
            Song s = current();
            pendingSeek = LibraryStore.get().prefs().getInt("rp", 0);
            for (Listener l : listeners) l.onSongChanged(s);
            notifyState();
        } catch (Exception ignored) {
        }
    }

    /** Stops playback entirely (from the notification close button). */
    public void stop() {
        pauseInternal(false);
        holdWifi(false);
        h.removeCallbacks(ticker);
        if (noisyRegistered) {
            try {
                ctx.unregisterReceiver(noisy);
            } catch (Exception ignored) {
            }
            noisyRegistered = false;
        }
        if (Build.VERSION.SDK_INT >= 26 && focusRequest != null) am.abandonAudioFocusRequest(focusRequest);
    }

    // ------------------------------------------------------------------ notify

    private void notifyState() {
        for (Listener l : listeners) l.onPlayStateChanged(playing);
    }

    private void notifyQueue() {
        for (Listener l : listeners) l.onQueueChanged();
    }

    private void notifyModes() {
        for (Listener l : listeners) l.onModesChanged();
    }
}
