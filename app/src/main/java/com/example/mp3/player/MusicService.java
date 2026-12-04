package com.example.mp3.player;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import androidx.core.content.ContextCompat;

import com.example.mp3.MainActivity;
import com.example.mp3.R;
import com.example.mp3.data.LibraryStore;
import com.example.mp3.model.Song;
import com.example.mp3.util.ArtLoader;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Foreground service: media notification, lock-screen controls and media buttons. */
public class MusicService extends Service implements PlaybackManager.Listener {

    public static final String CHANNEL = "playback";
    private static final int NOTIF_ID = 7;
    static final String A_TOGGLE = "toggle", A_NEXT = "next", A_PREV = "prev",
            A_FAV = "fav", A_CLOSE = "close";

    private static boolean sRunning;

    public static void start(Context c) {
        if (sRunning) return;
        try {
            ContextCompat.startForegroundService(c, new Intent(c, MusicService.class));
        } catch (Exception ignored) {
            // Starting from the background may be disallowed; playback continues regardless.
        }
    }

    public static void createChannel(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Đang phát nhạc",
                NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        ch.setDescription("Điều khiển nhạc đang phát");
        c.getSystemService(NotificationManager.class).createNotificationChannel(ch);
    }

    private MediaSession session;
    private NotificationManager nm;
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private Bitmap art;
    private long artFor = Long.MIN_VALUE;
    private boolean foreground;

    private PlaybackManager pm() {
        return PlaybackManager.get();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sRunning = true;
        nm = getSystemService(NotificationManager.class);
        session = new MediaSession(this, "AuroraMusic");
        session.setCallback(new MediaSession.Callback() {
            @Override
            public void onPlay() {
                pm().play();
            }

            @Override
            public void onPause() {
                pm().pause();
            }

            @Override
            public void onSkipToNext() {
                pm().next();
            }

            @Override
            public void onSkipToPrevious() {
                pm().previous();
            }

            @Override
            public void onSeekTo(long pos) {
                pm().seekTo((int) pos);
            }

            @Override
            public void onStop() {
                close();
            }

            @Override
            public void onCustomAction(String action, android.os.Bundle extras) {
                if (A_FAV.equals(action)) toggleFav();
            }
        });
        Intent open = new Intent(this, MainActivity.class).putExtra(MainActivity.EXTRA_OPEN_PLAYER, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        session.setSessionActivity(PendingIntent.getActivity(this, 1, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        session.setActive(true);
        pm().addListener(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Always satisfy the startForegroundService contract first.
        update(true);
        String a = intent == null ? null : intent.getAction();
        if (a != null) {
            switch (a) {
                case A_TOGGLE: pm().toggle(); break;
                case A_NEXT: pm().next(); break;
                case A_PREV: pm().previous(); break;
                case A_FAV: toggleFav(); break;
                case A_CLOSE: close(); return START_NOT_STICKY;
            }
        }
        if (!pm().isPlaying()) update(false);
        return START_NOT_STICKY;
    }

    private void toggleFav() {
        Song s = pm().current();
        if (s != null) LibraryStore.get().toggleFavorite(s);
        update(false);
    }

    private void close() {
        pm().stop();
        stopForegroundCompat(true);
        stopSelf();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        if (!pm().isPlaying()) close();
    }

    @Override
    public void onDestroy() {
        sRunning = false;
        pm().removeListener(this);
        session.setActive(false);
        session.release();
        exec.shutdown();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ------------------------------------------------------------------ listener

    @Override
    public void onSongChanged(Song song) {
        update(false);
    }

    @Override
    public void onPlayStateChanged(boolean playing) {
        update(false);
    }

    @Override
    public void onModesChanged() {
        update(false);
    }

    // ------------------------------------------------------------------ notification

    private void update(boolean forceForeground) {
        Song s = pm().current();
        if (s != null && s.id != artFor) {
            artFor = s.id;
            art = null;
            final Song target = s;
            exec.execute(() -> {
                Bitmap b = ArtLoader.loadSync(getApplicationContext(), target, 400);
                main.post(() -> {
                    if (pm().current() == target) {
                        art = b;
                        update(false);
                    }
                });
            });
        }
        updateSession(s);
        PlayerWidget.push(this, s, pm().isPlaying(), art);
        Notification n = build(s);
        boolean playing = pm().isPlaying();
        if (playing || forceForeground) {
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
                } else {
                    startForeground(NOTIF_ID, n);
                }
                foreground = true;
            } catch (Exception e) {
                nm.notify(NOTIF_ID, n);
            }
        } else {
            if (foreground) {
                stopForegroundCompat(false);
                foreground = false;
            }
            if (s != null) nm.notify(NOTIF_ID, n);
        }
    }

    @SuppressWarnings("deprecation")
    private void stopForegroundCompat(boolean remove) {
        if (Build.VERSION.SDK_INT >= 24) {
            stopForeground(remove ? STOP_FOREGROUND_REMOVE : STOP_FOREGROUND_DETACH);
        } else {
            stopForeground(remove);
        }
        if (remove) nm.cancel(NOTIF_ID);
    }

    private void updateSession(Song s) {
        if (s == null) return;
        MediaMetadata.Builder mb = new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, s.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, s.artist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, s.album)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, s.live ? 0 : pm().duration());
        if (art != null) mb.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art);
        session.setMetadata(mb.build());
        boolean fav = LibraryStore.get().isFavorite(s.id);
        PlaybackState.Builder pb = new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                        | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT
                        | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_STOP
                        | (s.live ? 0 : PlaybackState.ACTION_SEEK_TO))
                .addCustomAction(new PlaybackState.CustomAction.Builder(A_FAV,
                        fav ? "Bỏ thích" : "Yêu thích", fav ? R.drawable.ic_heart : R.drawable.ic_heart_outline).build())
                .setState(pm().isPlaying() ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                        pm().position(), pm().isPlaying() ? pm().speed() : 0f);
        session.setPlaybackState(pb.build());
    }

    private PendingIntent action(String a, int code) {
        Intent i = new Intent(this, MusicService.class).setAction(a);
        return PendingIntent.getService(this, code, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification.Action act(int icon, String title, String a, int code) {
        return new Notification.Action.Builder(Icon.createWithResource(this, icon), title, action(a, code)).build();
    }

    @SuppressWarnings("deprecation")
    private Notification build(Song s) {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        boolean playing = pm().isPlaying();
        boolean fav = s != null && LibraryStore.get().isFavorite(s.id);
        b.setSmallIcon(R.drawable.ic_note)
                .setContentTitle(s == null ? "Aurora Music" : s.title)
                .setContentText(s == null ? "" : s.artist)
                .setSubText(pm().sleepActive() ? "Hẹn giờ tắt đang bật"
                        : s != null && s.live ? "Đang phát trực tiếp" : null)
                .setLargeIcon(art)
                .setOngoing(playing)
                .setShowWhen(false)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(session.getController().getSessionActivity())
                .setDeleteIntent(action(A_CLOSE, 9))
                .addAction(act(fav ? R.drawable.ic_heart : R.drawable.ic_heart_outline, "Yêu thích", A_FAV, 2))
                .addAction(act(R.drawable.ic_prev, "Trước", A_PREV, 3))
                .addAction(act(playing ? R.drawable.ic_pause : R.drawable.ic_play,
                        playing ? "Tạm dừng" : "Phát", A_TOGGLE, 4))
                .addAction(act(R.drawable.ic_next, "Tiếp", A_NEXT, 5))
                .addAction(act(R.drawable.ic_close, "Đóng", A_CLOSE, 6))
                .setStyle(new Notification.MediaStyle()
                        .setMediaSession(session.getSessionToken())
                        .setShowActionsInCompactView(1, 2, 3));
        if (Build.VERSION.SDK_INT >= 31) {
            b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }
        return b.build();
    }
}
