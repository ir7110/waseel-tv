package com.ir7110.wassel;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Full-screen photo viewer. ◀ ▶ = previous/next, ▲ = rotate, OK = slideshow. */
public class ViewerActivity extends Activity {

    public static void open(Context c, ArrayList<String> paths, int index) {
        // keep the intent small
        if (paths.size() > 1500) {
            int from = Math.max(0, Math.min(index - 700, paths.size() - 1500));
            paths = new ArrayList<>(paths.subList(from, from + 1500));
            index -= from;
        }
        Intent i = new Intent(c, ViewerActivity.class);
        i.putStringArrayListExtra("paths", paths);
        i.putExtra("index", index);
        i.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (!(c instanceof Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(i);
    }

    private ImageView img;
    private TextView info;
    private ArrayList<String> paths = new ArrayList<>();
    private int idx, rot, gen;
    private boolean slideshow;
    private Bitmap current;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService ex = Executors.newSingleThreadExecutor();

    private final Runnable hideInfo = new Runnable() { public void run() { info.setVisibility(View.GONE); } };
    private final Runnable nextSlide = new Runnable() {
        public void run() { if (slideshow) { step(1); h.postDelayed(this, 5000); } }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        img = new ImageView(this);
        img.setScaleType(ImageView.ScaleType.FIT_CENTER);
        root.addView(img, new FrameLayout.LayoutParams(-1, -1));
        info = new TextView(this);
        info.setTextColor(Color.WHITE);
        info.setTextSize(18);
        int p = (int) (16 * getResources().getDisplayMetrics().density);
        info.setPadding(p * 2, p, p * 2, p);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xCC000000, 0x00000000});
        info.setBackground(bg);
        info.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        root.addView(info, lp);
        setContentView(root);
        load(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        load(intent);
    }

    private void load(Intent i) {
        ArrayList<String> l = i.getStringArrayListExtra("paths");
        if (l == null || l.isEmpty()) { finish(); return; }
        paths = l;
        idx = Math.max(0, Math.min(i.getIntExtra("index", 0), paths.size() - 1));
        rot = 0;
        show();
    }

    private void show() {
        final File f = new File(paths.get(idx));
        final int g = ++gen;
        info.setText(f.getName() + "     " + (idx + 1) + " / " + paths.size()
                + (slideshow ? "     ▶ عرض تلقائي" : "") + "\n◀ ▶ تنقّل   ▲ تدوير   OK عرض تلقائي");
        info.setVisibility(View.VISIBLE);
        h.removeCallbacks(hideInfo);
        h.postDelayed(hideInfo, 3500);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        final int target = Math.min(dm.widthPixels, dm.heightPixels);
        final int extraRot = rot;
        ex.execute(new Runnable() {
            public void run() {
                Bitmap b = null;
                try {
                    // decode only as big as the screen (1080p TV = ~1080px), saves lots of RAM
                    b = ThumbLoader.decodeSampled(f.getAbsolutePath(), target, false);
                    b = ThumbLoader.rotate(b, extraRot);
                } catch (Throwable ignored) {}
                final Bitmap fb = b;
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (g != gen || isFinishing()) { if (fb != null) fb.recycle(); return; }
                        Bitmap old = current;
                        img.setImageBitmap(fb);
                        current = fb;
                        if (old != null && old != fb) old.recycle();
                        if (fb == null) Toast.makeText(ViewerActivity.this, "ما قدرت أعرض هذي الصورة", Toast.LENGTH_SHORT).show();
                    }
                });
            }
        });
    }

    private void step(int d) {
        if (paths.isEmpty()) return;
        idx = (idx + d + paths.size()) % paths.size();
        rot = 0;
        show();
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_MEDIA_NEXT:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
            case KeyEvent.KEYCODE_CHANNEL_UP:
                step(1); return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
            case KeyEvent.KEYCODE_MEDIA_REWIND:
            case KeyEvent.KEYCODE_CHANNEL_DOWN:
                step(-1); return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                rot = (rot + 90) % 360; show(); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                info.setVisibility(View.VISIBLE);
                h.removeCallbacks(hideInfo);
                h.postDelayed(hideInfo, 3500);
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
                slideshow = !slideshow;
                h.removeCallbacks(nextSlide);
                if (slideshow) h.postDelayed(nextSlide, 5000);
                Toast.makeText(this, slideshow ? "▶ عرض تلقائي كل 5 ثواني" : "⏸ وقف العرض التلقائي", Toast.LENGTH_SHORT).show();
                return true;
        }
        return super.onKeyDown(code, e);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        slideshow = false;
        h.removeCallbacksAndMessages(null);
        ex.shutdownNow();
        img.setImageDrawable(null);
        if (current != null) { current.recycle(); current = null; }
    }
}
