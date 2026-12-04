package com.example.mp3.util;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import com.example.mp3.model.Song;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.Executors;

/**
 * "Thẻ lời": a lyric line printed on an ivory card, ready to share to a chat or a story.
 * Letterpress look of the "Phòng nghe xưa" theme: paper, ink, a cinnabar stamp, brass rules.
 * Every word stands upright; nothing is slanted or rotated.
 */
public final class LyricCard {

    private static final int W = 1080, H = 1350;
    private static final int PAPER = 0xFFEFE6D2, INK = 0xFF241C15, MUTED = 0xFF6A5A48,
            CINNABAR = 0xFFB8432F, BRASS = 0xFFC9A45C, AMBER = 0xFFF5A524;

    private LyricCard() {
    }

    /** Draws the card in the background and opens the share sheet. */
    public static void share(Context ctx, Song song, String line, long timeMs) {
        final Context c = ctx.getApplicationContext();
        Toast.makeText(ctx, "Đang in thẻ lời…", Toast.LENGTH_SHORT).show();
        Executors.newSingleThreadExecutor().execute(() -> {
            Uri uri = null;
            try {
                Bitmap art = ArtLoader.loadSync(c, song, 400);
                Bitmap card = draw(c, song, line, timeMs, art);
                File dir = new File(c.getCacheDir(), "cards");
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
                File[] old = dir.listFiles();
                if (old != null) for (File f : old) //noinspection ResultOfMethodCallIgnored
                    f.delete();
                File f = new File(dir, "the-loi-" + System.currentTimeMillis() + ".png");
                try (FileOutputStream out = new FileOutputStream(f)) {
                    card.compress(Bitmap.CompressFormat.PNG, 100, out);
                }
                card.recycle();
                uri = FileProvider.getUriForFile(c, c.getPackageName() + ".files", f);
            } catch (Exception ignored) {
            }
            final Uri u = uri;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (u == null) {
                    Toast.makeText(ctx, "Không in được thẻ lời", Toast.LENGTH_SHORT).show();
                    return;
                }
                Intent i = new Intent(Intent.ACTION_SEND)
                        .setType("image/png")
                        .putExtra(Intent.EXTRA_STREAM, u)
                        .putExtra(Intent.EXTRA_TEXT, "“" + line + "” — " + song.title + " · " + song.artist)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                Intent chooser = Intent.createChooser(i, "Gửi thẻ lời");
                if (!(ctx instanceof android.app.Activity)) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(chooser);
            });
        });
    }

    static Bitmap draw(Context c, Song song, String line, long timeMs, Bitmap art) {
        Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        cv.drawColor(PAPER);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        // paper grain: faint ink specks, the same on every card of this song
        Random rnd = new Random(song.id);
        p.setColor(INK);
        for (int i = 0; i < 2600; i++) {
            p.setAlpha(6 + rnd.nextInt(14));
            cv.drawCircle(rnd.nextFloat() * W, rnd.nextFloat() * H, 0.8f + rnd.nextFloat() * 1.6f, p);
        }

        // printed double border
        p.setStyle(Paint.Style.STROKE);
        p.setColor(INK);
        p.setAlpha(200);
        p.setStrokeWidth(4);
        cv.drawRect(44, 44, W - 44, H - 44, p);
        p.setAlpha(110);
        p.setStrokeWidth(2);
        cv.drawRect(60, 60, W - 60, H - 60, p);
        p.setStyle(Paint.Style.FILL);

        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        // nameplate
        tp.setTypeface(Fonts.display(c, true));
        tp.setColor(INK);
        tp.setTextSize(58);
        tp.setLetterSpacing(0.22f);
        tp.setTextAlign(Paint.Align.CENTER);
        cv.drawText("AURORA", W / 2f, 178, tp);
        tp.setTypeface(Fonts.label(c, false));
        tp.setTextSize(28);
        tp.setLetterSpacing(0.25f);
        tp.setColor(MUTED);
        String date = new SimpleDateFormat("dd.MM.yyyy", Locale.US).format(new Date());
        cv.drawText("THẺ LỜI  ·  " + date, W / 2f, 230, tp);
        p.setColor(BRASS);
        cv.drawRect(140, 266, W - 140, 269, p);
        cv.drawRect(140, 275, W - 140, 276, p);

        // the big cinnabar quote mark
        tp.setTextAlign(Paint.Align.LEFT);
        tp.setLetterSpacing(0);
        tp.setTypeface(Fonts.display(c, true));
        tp.setTextSize(220);
        tp.setColor(CINNABAR);
        cv.drawText("“", 104, 470, tp);

        // the lyric line, as large as it fits
        int textW = W - 2 * 120;
        tp.setColor(INK);
        tp.setTypeface(Fonts.display(c, true));
        float size = 86;
        StaticLayout lay;
        do {
            tp.setTextSize(size);
            lay = StaticLayout.Builder.obtain(line, 0, line.length(), tp, textW)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(0, 1.12f)
                    .setMaxLines(7)
                    .setEllipsize(android.text.TextUtils.TruncateAt.END)
                    .build();
            size -= 6;
        } while (lay.getHeight() > 380 && size > 44);
        // the lyric sits between the quote mark and the timeline, clear of the song block below
        float top = 430 + (390 - lay.getHeight()) / 2f;
        cv.save();
        cv.translate(120, top);
        lay.draw(cv);
        cv.restore();

        // a short timeline tick: where in the song this line sits  ●──── 0:42
        float ty = top + lay.getHeight() + 64;
        p.setColor(AMBER);
        cv.drawCircle(131, ty, 11, p);
        p.setColor(INK);
        p.setAlpha(90);
        cv.drawRect(152, ty - 1, 152 + 200, ty + 1, p);
        p.setAlpha(255);
        if (timeMs >= 0) {
            tp.setTypeface(Fonts.label(c, true));
            tp.setTextSize(34);
            tp.setLetterSpacing(0.1f);
            tp.setColor(CINNABAR);
            cv.drawText(Ui.time(timeMs), 152 + 200 + 20, ty + 12, tp);
        }

        // song: sleeve + title + artist
        float by = H - 330;
        p.setColor(INK);
        p.setAlpha(255);
        cv.drawRect(120, by - 34, W - 120, by - 32, p);
        RectF sleeve = new RectF(120, by, 120 + 170, by + 170);
        if (art != null) {
            Matrix m = new Matrix();
            float sc = Math.max(sleeve.width() / art.getWidth(), sleeve.height() / art.getHeight());
            m.setScale(sc, sc);
            m.postTranslate(sleeve.left, sleeve.top);
            BitmapShader sh = new BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            sh.setLocalMatrix(m);
            Paint ap = new Paint(Paint.ANTI_ALIAS_FLAG);
            ap.setShader(sh);
            cv.drawRoundRect(sleeve, 6, 6, ap);
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2);
        p.setColor(INK);
        p.setAlpha(160);
        cv.drawRoundRect(sleeve, 6, 6, p);
        p.setStyle(Paint.Style.FILL);

        float tx = sleeve.right + 34, tw = W - 120 - 200 - tx;
        tp.setTypeface(Fonts.display(c, true));
        tp.setLetterSpacing(0);
        tp.setColor(INK);
        tp.setTextSize(46);
        cv.drawText(fit(song.title, tp, tw), tx, by + 66, tp);
        tp.setTypeface(Fonts.body(c, false));
        tp.setTextSize(34);
        tp.setColor(MUTED);
        cv.drawText(fit(song.artist, tp, tw), tx, by + 118, tp);
        tp.setTypeface(Fonts.label(c, false));
        tp.setTextSize(24);
        tp.setLetterSpacing(0.2f);
        cv.drawText(song.live ? "PHÁT TRỰC TIẾP" : "NGHE TRÊN AURORA MUSIC", tx, by + 160, tp);

        // the cinnabar stamp, upright
        float sx = W - 120 - 82, sy = by + 85;
        p.setColor(CINNABAR);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(5);
        cv.drawCircle(sx, sy, 82, p);
        p.setStrokeWidth(2);
        cv.drawCircle(sx, sy, 70, p);
        p.setStyle(Paint.Style.FILL);
        tp.setColor(CINNABAR);
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setTypeface(Fonts.label(c, true));
        tp.setLetterSpacing(0.12f);
        tp.setTextSize(26);
        cv.drawText("ĐANG", sx, sy - 6, tp);
        cv.drawText("QUAY", sx, sy + 26, tp);
        return b;
    }

    private static String fit(String s, TextPaint tp, float w) {
        return android.text.TextUtils.ellipsize(s, tp, w, android.text.TextUtils.TruncateAt.END).toString();
    }
}
