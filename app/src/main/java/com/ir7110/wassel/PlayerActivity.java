package com.ir7110.wassel;

import android.app.Activity;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.MediaController;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.io.File;

/** Plays video/audio with the TV's own (hardware) decoder – the lightest option. */
public class PlayerActivity extends Activity {
    private VideoView vv;
    private MediaController mc;
    private int resumeAt = 0;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        String path = getIntent().getStringExtra("path");
        if (path == null) { finish(); return; }
        File f = new File(path);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        if ("audio".equals(Storage.kind(f))) {
            TextView t = new TextView(this);
            t.setText("🎵\n" + f.getName());
            t.setTextColor(Color.WHITE);
            t.setTextSize(28);
            t.setGravity(Gravity.CENTER);
            root.addView(t, new FrameLayout.LayoutParams(-1, -1));
        }
        vv = new VideoView(this);
        root.addView(vv, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        setContentView(root);

        mc = new MediaController(this);
        mc.setAnchorView(vv);
        vv.setMediaController(mc);
        vv.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override public void onPrepared(MediaPlayer mp) {
                if (resumeAt > 0) vv.seekTo(resumeAt);
                vv.start();
                mc.show(3000);
            }
        });
        vv.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            @Override public boolean onError(MediaPlayer mp, int what, int extra) {
                Toast.makeText(PlayerActivity.this, "التلفزيون ما يقدر يشغّل هذي الصيغة 😕", Toast.LENGTH_LONG).show();
                finish();
                return true;
            }
        });
        vv.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
            @Override public void onCompletion(MediaPlayer mp) { finish(); }
        });
        vv.setVideoPath(path);
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (vv == null) return super.onKeyDown(code, e);
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                if (vv.isPlaying()) vv.pause(); else vv.start();
                mc.show(3000);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                vv.seekTo(Math.min(vv.getDuration(), vv.getCurrentPosition() + 10000));
                mc.show(3000);
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                vv.seekTo(Math.max(0, vv.getCurrentPosition() - 10000));
                mc.show(3000);
                return true;
        }
        return super.onKeyDown(code, e);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (vv != null) { resumeAt = vv.getCurrentPosition(); vv.pause(); }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (vv != null) vv.stopPlayback();
    }
}
