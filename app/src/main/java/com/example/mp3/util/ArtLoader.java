package com.example.mp3.util;

import android.content.ContentUris;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.util.LruCache;
import android.util.Size;
import android.widget.ImageView;

import androidx.annotation.Nullable;

import com.example.mp3.R;
import com.example.mp3.model.Song;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Asynchronous album-art loading with memory cache and beautiful generated fallbacks. */
public final class ArtLoader {

    public interface Callback {
        void onArt(Bitmap bitmap, boolean real);
    }

    private static final LruCache<String, Bitmap> CACHE =
            new LruCache<String, Bitmap>((int) (Runtime.getRuntime().maxMemory() / 7)) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return value.getByteCount();
                }
            };
    private static final Set<String> MISSING = ConcurrentHashMap.newKeySet();
    private static final ExecutorService EXEC = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** Printed-sleeve palette: {ground, print}. Flat colours only, like old letterpress sleeves. */
    private static final int[][] PALETTE = {
            {0xFFB8432F, 0xFFF3E6CC}, {0xFF2F4F6F, 0xFFF3E6CC}, {0xFFD1A54A, 0xFF241C15},
            {0xFF5E6B3A, 0xFFF3E6CC}, {0xFF6E3B4A, 0xFFF3E6CC}, {0xFF2E5E5A, 0xFFF3E6CC},
            {0xFF8A5A34, 0xFFF3E6CC}, {0xFFE3D6B8, 0xFF241C15},
    };

    private ArtLoader() {
    }

    private static int bucket(int px) {
        return px <= 160 ? 160 : px <= 400 ? 400 : 800;
    }

    private static String key(Song s, int px) {
        return s.artKey() + "@" + bucket(px);
    }

    /** Seed of the printed sleeve: the album, or the name itself for online songs and stations. */
    public static String seed(Song s) {
        return s.isOnline() ? s.title : s.album;
    }

    public static int[] colorsFor(String seed) {
        int h = seed == null ? 0 : seed.hashCode();
        return PALETTE[Math.abs(h % PALETTE.length)];
    }

    /** Loads into an ImageView, handling recycling. */
    public static void load(ImageView iv, Song s, int px) {
        if (s == null) {
            iv.setTag(R.id.art_key, null);
            iv.setImageBitmap(generated(null, bucket(px)));
            return;
        }
        final String key = key(s, px);
        iv.setTag(R.id.art_key, key);
        Bitmap cached = CACHE.get(key);
        if (cached != null) {
            iv.setImageBitmap(cached);
            return;
        }
        iv.setImageBitmap(generated(seed(s), Math.min(bucket(px), 400)));
        if (MISSING.contains(s.artKey())) return;
        final Context app = iv.getContext().getApplicationContext();
        EXEC.execute(() -> {
            Bitmap b = loadReal(app, s, bucket(px));
            if (b == null) return;
            MAIN.post(() -> {
                if (key.equals(iv.getTag(R.id.art_key))) {
                    iv.setImageBitmap(b);
                    iv.setAlpha(0f);
                    iv.animate().alpha(1f).setDuration(220).start();
                }
            });
        });
    }

    /** Loads art (real or generated) and delivers it on the main thread. */
    public static void load(Context c, Song s, int px, Callback cb) {
        if (s == null) {
            cb.onArt(generated(null, bucket(px)), false);
            return;
        }
        Bitmap cached = CACHE.get(key(s, px));
        if (cached != null) {
            cb.onArt(cached, true);
            return;
        }
        final Context app = c.getApplicationContext();
        EXEC.execute(() -> {
            Bitmap b = MISSING.contains(s.artKey()) ? null : loadReal(app, s, bucket(px));
            boolean real = b != null;
            Bitmap res = real ? b : generated(seed(s), bucket(px));
            MAIN.post(() -> cb.onArt(res, real));
        });
    }

    /** Synchronous variant for background threads (notifications). */
    public static Bitmap loadSync(Context c, Song s, int px) {
        Bitmap cached = CACHE.get(key(s, px));
        if (cached != null) return cached;
        Bitmap b = MISSING.contains(s.artKey()) ? null : loadReal(c, s, bucket(px));
        return b != null ? b : generated(seed(s), bucket(px));
    }

    @Nullable
    private static Bitmap loadReal(Context c, Song s, int px) {
        String key = key(s, px);
        Bitmap b = CACHE.get(key);
        if (b != null) return b;
        try {
            if (s.artUrl != null) {
                // online songs and stations: cover or logo from the web
                b = fetch(s.artUrl, px);
                if (b != null) CACHE.put(key, b);
                else MISSING.add(s.artKey());
                return b;
            }
            if (Build.VERSION.SDK_INT >= 29 && s.albumId > 0) {
                try {
                    Uri au = ContentUris.withAppendedId(MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI, s.albumId);
                    b = c.getContentResolver().loadThumbnail(au, new Size(px, px), null);
                } catch (Exception ignored) {
                }
                if (b == null && s.uri.startsWith("content://media")) {
                    try {
                        b = c.getContentResolver().loadThumbnail(Uri.parse(s.uri), new Size(px, px), null);
                    } catch (Exception ignored) {
                    }
                }
            } else if (s.albumId > 0) {
                Uri au = ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), s.albumId);
                try (ParcelFileDescriptor pfd = c.getContentResolver().openFileDescriptor(au, "r")) {
                    if (pfd != null) b = decodeFd(pfd, px);
                } catch (Exception ignored) {
                }
            }
            if (b == null && !s.isDemo() && !s.isOnline()) {
                MediaMetadataRetriever r = new MediaMetadataRetriever();
                try {
                    r.setDataSource(c, Uri.parse(s.uri));
                    byte[] pic = r.getEmbeddedPicture();
                    if (pic != null) b = decodeBytes(pic, px);
                } catch (Exception ignored) {
                } finally {
                    try {
                        r.release();
                    } catch (Exception ignored) {
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        if (b != null) CACHE.put(key, b);
        else MISSING.add(s.artKey());
        return b;
    }

    @Nullable
    private static Bitmap fetch(String url, int px) {
        java.net.HttpURLConnection c = null;
        try {
            c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            c.setConnectTimeout(6000);
            c.setReadTimeout(8000);
            c.setRequestProperty("User-Agent", "AuroraMusic/1.0 (Android)");
            if (c.getResponseCode() >= 400) return null;
            try (java.io.InputStream in = c.getInputStream()) {
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[16 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    bo.write(buf, 0, n);
                    if (bo.size() > 4 * 1024 * 1024) return null; // not a cover
                }
                byte[] data = bo.toByteArray();
                Bitmap b = decodeBytes(data, px);
                // tiny station icons look blurry on a big sleeve: let the printed sleeve show instead
                if (b != null && Math.max(b.getWidth(), b.getHeight()) < 48) return null;
                return b;
            }
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static Bitmap decodeFd(ParcelFileDescriptor pfd, int px) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFileDescriptor(pfd.getFileDescriptor(), null, o);
        o.inSampleSize = sample(o, px);
        o.inJustDecodeBounds = false;
        return BitmapFactory.decodeFileDescriptor(pfd.getFileDescriptor(), null, o);
    }

    private static Bitmap decodeBytes(byte[] data, int px) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        o.inSampleSize = sample(o, px);
        o.inJustDecodeBounds = false;
        return BitmapFactory.decodeByteArray(data, 0, data.length, o);
    }

    private static int sample(BitmapFactory.Options o, int px) {
        int s = 1;
        while (o.outWidth / (s * 2) >= px && o.outHeight / (s * 2) >= px) s *= 2;
        return s;
    }

    /**
     * Generated cover in the style of a vintage printed record sleeve: one flat ground colour,
     * one print colour, and a simple letterpress motif chosen from the seed. Cached per seed.
     */
    public static Bitmap generated(String seed, int px) {
        String key = "gen:" + seed + "@" + px;
        Bitmap b = CACHE.get(key);
        if (b != null) return b;
        int[] cols = colorsFor(seed);
        int ground = cols[0], print = cols[1];
        int h = seed == null ? 7 : Math.abs(seed.hashCode());
        b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        c.drawColor(ground);
        float u = px / 100f;
        int motif = (h / PALETTE.length) % 5;
        p.setColor(print);
        switch (motif) {
            case 0: { // halftone sun in a corner + one ring
                p.setAlpha(150);
                float cx = 78 * u, cy = 22 * u, r = 40 * u;
                for (float y = cy - r; y <= cy + r; y += 4.2f * u) {
                    for (float x = cx - r; x <= cx + r; x += 4.2f * u) {
                        float dd = (float) Math.hypot(x - cx, y - cy);
                        if (dd <= r) c.drawCircle(x, y, 1.1f * u * (1.2f - dd / r * 0.6f), p);
                    }
                }
                p.setAlpha(210);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.6f * u);
                c.drawCircle(86 * u, 14 * u, 30 * u, p);
                break;
            }
            case 1: { // diagonal rain lines
                p.setAlpha(80);
                p.setStrokeWidth(1.2f * u);
                for (float x = -100 * u; x < 100 * u; x += 9 * u) c.drawLine(x, 100 * u, x + 50 * u, 0, p);
                break;
            }
            case 2: { // concentric grooves
                p.setAlpha(95);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.4f * u);
                for (float r = 8 * u; r < 80 * u; r += 9 * u) c.drawCircle(50 * u, 60 * u, r, p);
                break;
            }
            case 3: { // rising half sun over horizon lines
                p.setAlpha(225);
                c.drawCircle(50 * u, 70 * u, 26 * u, p);
                p.setColor(ground);
                c.drawRect(0, 70 * u, px, px, p);
                p.setColor(print);
                p.setAlpha(170);
                for (int i = 0; i < 4; i++) c.drawRect(0, (74 + i * 6) * u, px, (75.6f + i * 6) * u, p);
                break;
            }
            default: { // big disc with wind lines
                p.setAlpha(60);
                c.drawCircle(72 * u, 32 * u, 30 * u, p);
                p.setAlpha(200);
                float[] lens = {62, 44, 70, 36, 54};
                for (int i = 0; i < lens.length; i++) {
                    float y = (52 + i * 8) * u;
                    c.drawRect(8 * u, y, (8 + lens[(i + h) % lens.length]) * u, y + 1.8f * u, p);
                }
            }
        }
        // thin printed border, like the edge of a sleeve
        p.setStyle(Paint.Style.STROKE);
        p.setColor(print);
        p.setAlpha(70);
        p.setStrokeWidth(Math.max(1f, 1.2f * u));
        c.drawRect(5 * u, 5 * u, px - 5 * u, px - 5 * u, p);
        CACHE.put(key, b);
        return b;
    }
}
