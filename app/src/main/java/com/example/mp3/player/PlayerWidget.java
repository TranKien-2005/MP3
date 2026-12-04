package com.example.mp3.player;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Build;
import android.widget.RemoteViews;

import com.example.mp3.MainActivity;
import com.example.mp3.R;
import com.example.mp3.model.Song;
import com.example.mp3.util.ArtLoader;

/** Home-screen widget: cover, title and prev / play-pause / next controls. */
public class PlayerWidget extends AppWidgetProvider {

    private static Bitmap lastArt;
    private static long lastArtFor = Long.MIN_VALUE;

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        PlaybackManager pm = PlaybackManager.get();
        Song s = pm.current();
        Bitmap art = s != null && s.id == lastArtFor ? lastArt : null;
        if (s != null && art == null) {
            art = ArtLoader.generated(s.album, 300);
        }
        m.updateAppWidget(ids, views(c, s, pm.isPlaying(), art));
    }

    /** Called by {@link MusicService} whenever the song, art or play state changes. */
    static void push(Context c, Song s, boolean playing, Bitmap art) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, PlayerWidget.class));
        if (ids == null || ids.length == 0) return;
        if (s != null && art != null) {
            lastArt = art;
            lastArtFor = s.id;
        } else if (s != null && s.id == lastArtFor) {
            art = lastArt;
        } else if (s != null) {
            art = ArtLoader.generated(s.album, 300);
        }
        m.updateAppWidget(ids, views(c, s, playing, art));
    }

    private static Bitmap lastRecord;
    private static Bitmap lastRecordFrom;

    /** The cover becomes the label of a record on a brass-rimmed platter. */
    private static Bitmap record(Bitmap art) {
        if (art == null) return null;
        if (art == lastRecordFrom && lastRecord != null) return lastRecord;
        int px = 252;
        Bitmap b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas c = new android.graphics.Canvas(b);
        android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG
                | android.graphics.Paint.FILTER_BITMAP_FLAG);
        float cx = px / 2f, r = px / 2f;
        p.setColor(0xFFC9A45C);
        c.drawCircle(cx, cx, r, p);
        p.setColor(0xFF161210);
        c.drawCircle(cx, cx, r * 0.94f, p);
        p.setStyle(android.graphics.Paint.Style.STROKE);
        p.setStrokeWidth(1.2f);
        for (float f = 0.42f; f < 0.92f; f += 0.06f) {
            p.setColor(0x24FFF0DC);
            c.drawCircle(cx, cx, r * f, p);
        }
        p.setStyle(android.graphics.Paint.Style.FILL);
        p.setColor(0xFF000000); // opaque again: the groove colour carried a low alpha
        android.graphics.BitmapShader sh = new android.graphics.BitmapShader(art,
                android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP);
        float label = r * 0.36f;
        float scale = label * 2f / Math.min(art.getWidth(), art.getHeight());
        android.graphics.Matrix m = new android.graphics.Matrix();
        m.setScale(scale, scale);
        m.postTranslate(cx - art.getWidth() * scale / 2f, cx - art.getHeight() * scale / 2f);
        sh.setLocalMatrix(m);
        p.setShader(sh);
        c.drawCircle(cx, cx, label, p);
        p.setShader(null);
        p.setColor(0xFFD9D0BF);
        c.drawCircle(cx, cx, r * 0.035f, p);
        lastRecordFrom = art;
        lastRecord = b;
        return b;
    }

    private static RemoteViews views(Context c, Song s, boolean playing, Bitmap art) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_player);
        if (s != null) {
            v.setTextViewText(R.id.w_caption, playing ? "ĐANG QUAY · AURORA" : "TẠM DỪNG · AURORA");
            v.setTextViewText(R.id.w_title, s.title);
            v.setTextViewText(R.id.w_artist, s.artist);
        } else {
            v.setTextViewText(R.id.w_caption, "AURORA · ĐÀI");
            v.setTextViewText(R.id.w_title, "Aurora Music");
            v.setTextViewText(R.id.w_artist, "Chạm để mở và dò một đài");
        }
        Bitmap rec = record(art);
        if (rec != null) v.setImageViewBitmap(R.id.w_art, rec);
        else v.setImageViewResource(R.id.w_art, R.drawable.widget_art_placeholder);
        v.setImageViewResource(R.id.w_play, playing ? R.drawable.ic_pause : R.drawable.ic_play);
        // like a radio band key: the play key stays pressed down while music plays
        v.setInt(R.id.w_play, "setBackgroundResource", playing ? R.drawable.bg_key_down : R.drawable.bg_key);
        v.setContentDescription(R.id.w_play, playing ? "Tạm dừng" : "Phát");
        Intent open = new Intent(c, MainActivity.class).putExtra(MainActivity.EXTRA_OPEN_PLAYER, s != null)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        v.setOnClickPendingIntent(R.id.w_root, PendingIntent.getActivity(c, 40, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        v.setOnClickPendingIntent(R.id.w_play, s == null
                ? PendingIntent.getActivity(c, 41, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT)
                : service(c, MusicService.A_TOGGLE, 42));
        v.setOnClickPendingIntent(R.id.w_next, service(c, MusicService.A_NEXT, 43));
        v.setOnClickPendingIntent(R.id.w_prev, service(c, MusicService.A_PREV, 44));
        return v;
    }

    private static PendingIntent service(Context c, String action, int code) {
        Intent i = new Intent(c, MusicService.class).setAction(action);
        int f = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        return Build.VERSION.SDK_INT >= 26 ? PendingIntent.getForegroundService(c, code, i, f)
                : PendingIntent.getService(c, code, i, f);
    }
}
