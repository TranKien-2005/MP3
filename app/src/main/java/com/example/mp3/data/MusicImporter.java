package com.example.mp3.data;

import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;
import android.webkit.URLUtil;

import androidx.core.content.ContextCompat;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * "Upload" music into the app: copies picked / shared audio files (device storage, Downloads,
 * Google Drive, Zalo…) into the shared Music/Aurora Music folder, or downloads a song from a
 * link with the system DownloadManager. Imported songs are real files, so they survive an
 * app reinstall and also show up in other players.
 */
public final class MusicImporter {

    public static final String FOLDER = "Aurora Music";

    public interface Progress {
        void onProgress(int done, int total, String currentName);

        void onFinished(int added, int skipped, int failed);
    }

    private static final ExecutorService io = Executors.newSingleThreadExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static BroadcastReceiver downloadReceiver;

    private MusicImporter() {
    }

    // ------------------------------------------------------------------ copy picked / shared files

    public static void importUris(Context ctx, List<Uri> uris, Progress p) {
        final Context c = ctx.getApplicationContext();
        io.execute(() -> {
            int added = 0, skipped = 0, failed = 0;
            for (int i = 0; i < uris.size(); i++) {
                Uri u = uris.get(i);
                String name = displayName(c, u);
                final int done = i;
                final String shown = name;
                main.post(() -> p.onProgress(done, uris.size(), shown));
                try {
                    String mime = mimeOf(c, u, name);
                    if (!isAudio(mime, name)) {
                        failed++;
                        continue;
                    }
                    if (alreadyImported(c, name) || alreadyOnDevice(c, u, name)) {
                        skipped++;
                        continue;
                    }
                    if (copy(c, u, name, mime)) added++;
                    else failed++;
                } catch (Exception e) {
                    failed++;
                }
            }
            final int a = added, s = skipped, f = failed;
            // give the media scanner a moment to read durations / tags
            main.postDelayed(() -> {
                MusicRepository.get().load();
                p.onFinished(a, s, f);
            }, a > 0 ? 900 : 0);
        });
    }

    private static boolean copy(Context c, Uri src, String name, String mime) throws Exception {
        ContentResolver cr = c.getContentResolver();
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Audio.Media.DISPLAY_NAME, name);
            v.put(MediaStore.Audio.Media.MIME_TYPE, mime);
            v.put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/" + FOLDER);
            v.put(MediaStore.Audio.Media.IS_MUSIC, 1);
            v.put(MediaStore.Audio.Media.IS_PENDING, 1);
            Uri dst = cr.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v);
            if (dst == null) return false;
            boolean ok = false;
            try (InputStream in = cr.openInputStream(src); OutputStream out = cr.openOutputStream(dst)) {
                if (in != null && out != null) {
                    pipe(in, out);
                    ok = true;
                }
            } finally {
                if (ok) {
                    ContentValues done = new ContentValues();
                    done.put(MediaStore.Audio.Media.IS_PENDING, 0);
                    cr.update(dst, done, null, null);
                } else {
                    cr.delete(dst, null, null);
                }
            }
            return ok;
        }
        File dir = legacyDir(c);
        if (!dir.exists() && !dir.mkdirs()) return false;
        File f = unique(dir, name);
        try (InputStream in = cr.openInputStream(src); OutputStream out = new FileOutputStream(f)) {
            if (in == null) return false;
            pipe(in, out);
        }
        MediaScannerConnection.scanFile(c, new String[]{f.getAbsolutePath()}, new String[]{mime}, null);
        return true;
    }

    private static File legacyDir(Context c) {
        File base = c.getExternalFilesDir(Environment.DIRECTORY_MUSIC);
        return new File(base != null ? base : c.getFilesDir(), FOLDER);
    }

    private static File unique(File dir, String name) {
        File f = new File(dir, name);
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name, ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 2; f.exists(); i++) f = new File(dir, stem + " (" + i + ")" + ext);
        return f;
    }

    private static void pipe(InputStream in, OutputStream out) throws Exception {
        byte[] buf = new byte[64 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        out.flush();
    }

    /** Skip a file that is already in Music/Aurora Music with the same name. */
    private static boolean alreadyImported(Context c, String name) {
        if (Build.VERSION.SDK_INT < 29) return new File(legacyDir(c), name).exists();
        String sel = MediaStore.Audio.Media.DISPLAY_NAME + "=? AND " + MediaStore.Audio.Media.RELATIVE_PATH + " LIKE ?";
        try (Cursor cur = c.getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.Audio.Media._ID}, sel,
                new String[]{name, "%" + FOLDER + "%"}, null)) {
            return cur != null && cur.getCount() > 0;
        } catch (Exception e) {
            return false;
        }
    }

    /** The picked file is itself a song the library already shows (same name and size). */
    private static boolean alreadyOnDevice(Context c, Uri u, String name) {
        long size = -1;
        try (Cursor cur = c.getContentResolver().query(u, new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (cur != null && cur.moveToFirst() && !cur.isNull(0)) size = cur.getLong(0);
        } catch (Exception ignored) {
        }
        if (size <= 0) return false;
        try (Cursor cur = c.getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.Audio.Media._ID},
                MediaStore.Audio.Media.DISPLAY_NAME + "=? AND " + MediaStore.Audio.Media.SIZE + "=?",
                new String[]{name, String.valueOf(size)}, null)) {
            return cur != null && cur.getCount() > 0;
        } catch (Exception e) {
            return false;
        }
    }

    public static String displayName(Context c, Uri u) {
        String name = null;
        try (Cursor cur = c.getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cur != null && cur.moveToFirst()) name = cur.getString(0);
        } catch (Exception ignored) {
        }
        if (name == null || name.trim().isEmpty()) name = u.getLastPathSegment();
        if (name == null || name.trim().isEmpty()) name = "Bai hat " + System.currentTimeMillis();
        name = name.replaceAll("[\\\\/:*?\"<>|]", "_");
        if (!name.contains(".")) name += ".mp3";
        return name;
    }

    private static String mimeOf(Context c, Uri u, String name) {
        String m = c.getContentResolver().getType(u);
        if (m == null || m.equals("application/octet-stream")) {
            String ext = MimeTypeMap.getFileExtensionFromUrl(name.replace(' ', '_')).toLowerCase(Locale.US);
            String g = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            if (g != null) m = g;
        }
        return m == null ? "audio/mpeg" : m;
    }

    private static boolean isAudio(String mime, String name) {
        if (mime.startsWith("audio/") || mime.equals("application/ogg")) return true;
        String n = name.toLowerCase(Locale.US);
        return n.endsWith(".mp3") || n.endsWith(".m4a") || n.endsWith(".flac") || n.endsWith(".wav")
                || n.endsWith(".ogg") || n.endsWith(".opus") || n.endsWith(".aac") || n.endsWith(".wma");
    }

    // ------------------------------------------------------------------ download from a link

    /** Returns null when queued, or an error message for the user. */
    public static String download(Context ctx, String url) {
        return download(ctx, url, null);
    }

    /** Same, with a chosen file name (e.g. "Artist - Title.mp3" for an online song). */
    public static String download(Context ctx, String url, String fileName) {
        url = url == null ? "" : url.trim();
        if (!URLUtil.isNetworkUrl(url)) return "Đường link không hợp lệ (cần bắt đầu bằng http:// hoặc https://)";
        Context c = ctx.getApplicationContext();
        String name = fileName != null ? fileName : URLUtil.guessFileName(url, null, null);
        if (name == null || name.endsWith(".bin")) name = "Bai hat " + System.currentTimeMillis() + ".mp3";
        try {
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url))
                    .setTitle(name)
                    .setDescription("Aurora Music đang tải bài hát")
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setAllowedOverMetered(true);
            if (Build.VERSION.SDK_INT >= 29) {
                r.setDestinationInExternalPublicDir(Environment.DIRECTORY_MUSIC, FOLDER + "/" + name);
            } else {
                r.setDestinationInExternalFilesDir(c, Environment.DIRECTORY_MUSIC, FOLDER + "/" + name);
            }
            DownloadManager dm = (DownloadManager) c.getSystemService(Context.DOWNLOAD_SERVICE);
            dm.enqueue(r);
            listenForDownloads(c);
            return null;
        } catch (Exception e) {
            return "Không tải được: " + e.getMessage();
        }
    }

    private static synchronized void listenForDownloads(Context c) {
        if (downloadReceiver != null) return;
        downloadReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                // the download provider scans the file; reload once it is indexed
                main.postDelayed(() -> MusicRepository.get().load(), 1200);
            }
        };
        ContextCompat.registerReceiver(c, downloadReceiver, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
                ContextCompat.RECEIVER_EXPORTED);
    }
}
