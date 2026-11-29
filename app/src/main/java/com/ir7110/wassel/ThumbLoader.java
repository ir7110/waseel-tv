package com.ir7110.wassel;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.drawable.Drawable;
import android.media.ExifInterface;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Light thumbnail loader for a weak TV: ONE background thread, small RGB_565 bitmaps,
 * small memory cache. Video thumbnails are skipped on purpose (too heavy for 2 cores).
 */
public class ThumbLoader {
    private static final Object DECODE_LOCK = new Object();

    private final Context ctx;
    private final LruCache<String, Bitmap> cache;
    private final ExecutorService ex = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    public ThumbLoader(Context c) {
        ctx = c.getApplicationContext();
        int kb = (int) (Runtime.getRuntime().maxMemory() / 1024 / 10);
        cache = new LruCache<String, Bitmap>(kb) {
            @Override protected int sizeOf(String k, Bitmap b) { return Math.max(1, b.getByteCount() / 1024); }
        };
    }

    public void load(final File f, final String kind, final ImageView iv) {
        final String key = f.getAbsolutePath() + ":" + f.lastModified();
        iv.setTag(key);
        Bitmap b = cache.get(key);
        if (b != null) { iv.setImageBitmap(b); return; }
        iv.setImageDrawable(null);
        if (!kind.equals("image") && !kind.equals("apk")) return;
        ex.execute(new Runnable() {
            @Override public void run() {
                if (!key.equals(iv.getTag())) return; // scrolled away already
                Bitmap bm = null;
                try {
                    bm = kind.equals("image") ? decodeSampled(f.getAbsolutePath(), 200, true) : apkIcon(f);
                } catch (Throwable ignored) {}
                if (bm == null) return;
                cache.put(key, bm);
                final Bitmap fb = bm;
                main.post(new Runnable() {
                    @Override public void run() { if (key.equals(iv.getTag())) iv.setImageBitmap(fb); }
                });
            }
        });
    }

    public void clear() { cache.evictAll(); }

    /** Decode an image so its smaller side is about `target` px. */
    public static Bitmap decodeSampled(String path, int target, boolean small) {
        synchronized (DECODE_LOCK) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, o);
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            int s = 1;
            while (o.outWidth / (s * 2) >= target && o.outHeight / (s * 2) >= target) s *= 2;
            for (int attempt = 0; attempt < 3; attempt++) {
                try {
                    BitmapFactory.Options d = new BitmapFactory.Options();
                    d.inSampleSize = s;
                    d.inPreferredConfig = small ? Bitmap.Config.RGB_565 : Bitmap.Config.ARGB_8888;
                    Bitmap b = BitmapFactory.decodeFile(path, d);
                    if (b == null) return null;
                    return rotate(b, exifRotation(path));
                } catch (OutOfMemoryError oom) {
                    s *= 2;
                }
            }
            return null;
        }
    }

    public static Bitmap rotate(Bitmap b, int deg) {
        if (deg % 360 == 0 || b == null) return b;
        Matrix m = new Matrix();
        m.postRotate(deg);
        Bitmap r = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
        if (r != b) b.recycle();
        return r;
    }

    public static int exifRotation(String path) {
        try {
            ExifInterface e = new ExifInterface(path);
            switch (e.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                case ExifInterface.ORIENTATION_ROTATE_90: return 90;
                case ExifInterface.ORIENTATION_ROTATE_180: return 180;
                case ExifInterface.ORIENTATION_ROTATE_270: return 270;
                default: return 0;
            }
        } catch (Throwable t) {
            return 0;
        }
    }

    private Bitmap apkIcon(File f) {
        PackageManager pm = ctx.getPackageManager();
        PackageInfo pi = pm.getPackageArchiveInfo(f.getAbsolutePath(), 0);
        if (pi == null || pi.applicationInfo == null) return null;
        pi.applicationInfo.sourceDir = f.getAbsolutePath();
        pi.applicationInfo.publicSourceDir = f.getAbsolutePath();
        Drawable d = pi.applicationInfo.loadIcon(pm);
        if (d == null) return null;
        Bitmap b = Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        d.setBounds(0, 0, 144, 144);
        d.draw(c);
        return b;
    }
}
