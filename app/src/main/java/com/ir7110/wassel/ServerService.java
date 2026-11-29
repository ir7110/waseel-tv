package com.ir7110.wassel;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.io.File;
import java.util.ArrayList;

/** Keeps the receiver running (also while you watch something else on the TV). */
public class ServerService extends Service implements WebServer.Listener {

    public static volatile ServerService instance;
    /** The screen that wants live updates (MainActivity while visible). */
    public static volatile WebServer.Listener ui;

    private WebServer server;
    private Handler main;
    private WifiManager.WifiLock wifiLock;

    public static void start(Context c) {
        Intent i = new Intent(c, ServerService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Exception ignored) {}
    }

    public static void stop(Context c) {
        c.stopService(new Intent(c, ServerService.class));
    }

    public static int port() {
        ServerService s = instance;
        return s != null && s.server != null ? s.server.getPort() : -1;
    }

    public static void updateToken(String t) {
        ServerService s = instance;
        if (s != null && s.server != null) s.server.setToken(t);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        main = new Handler(Looper.getMainLooper());
        startForeground(1, buildNotif());
        server = new WebServer(this, Prefs.token(this), this);
        try {
            server.start(8765);
        } catch (Exception e) {
            server = null;
        }
        instance = this;
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "waseel");
                wifiLock.setReferenceCounted(false);
                wifiLock.acquire();
            }
        } catch (Exception ignored) {}
        onChanged();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(1, buildNotif());
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        instance = null;
        if (server != null) server.stop();
        try { if (wifiLock != null) wifiLock.release(); } catch (Exception ignored) {}
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @SuppressWarnings("deprecation")
    private Notification buildNotif() {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            NotificationChannel ch = new NotificationChannel("srv", "استقبال الملفات", NotificationManager.IMPORTANCE_LOW);
            nm.createNotificationChannel(ch);
            b = new Notification.Builder(this, "srv");
        } else {
            b = new Notification.Builder(this);
        }
        PendingIntent pi = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        return b.setContentTitle("وصيل")
                .setContentText("جاهز يستقبل من الجوال")
                .setSmallIcon(R.drawable.ic_stat)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }

    // ---- forward server events to the main thread / visible screen

    @Override public void onUploadStart(final String name, final long size) {
        main.post(new Runnable() { public void run() { WebServer.Listener l = ui; if (l != null) l.onUploadStart(name, size); } });
    }

    @Override public void onUploadProgress(final String name, final long done, final long total) {
        main.post(new Runnable() { public void run() { WebServer.Listener l = ui; if (l != null) l.onUploadProgress(name, done, total); } });
    }

    @Override public void onUploadDone(final String rel, final String name) {
        main.post(new Runnable() {
            public void run() {
                WebServer.Listener l = ui;
                if (l != null) { l.onUploadDone(rel, name); return; }
                // App not on screen: show new photos directly (Android 7 allows this).
                if (!Prefs.autoShow(ServerService.this)) return;
                try {
                    File f = Storage.resolve(ServerService.this, rel);
                    if (!"image".equals(Storage.kind(f))) return;
                    ArrayList<String> paths = new ArrayList<>();
                    File p = f.getParentFile();
                    if (p != null) for (File x : Storage.list(p)) if ("image".equals(Storage.kind(x))) paths.add(x.getAbsolutePath());
                    int idx = paths.indexOf(f.getAbsolutePath());
                    if (idx < 0) { paths.add(0, f.getAbsolutePath()); idx = 0; }
                    ViewerActivity.open(ServerService.this, paths, idx);
                } catch (Exception ignored) {}
            }
        });
    }

    @Override public void onUploadFailed(final String name, final String why) {
        main.post(new Runnable() { public void run() { WebServer.Listener l = ui; if (l != null) l.onUploadFailed(name, why); } });
    }

    @Override public void onText(final String rel, final String text) {
        main.post(new Runnable() {
            public void run() {
                WebServer.Listener l = ui;
                if (l != null) l.onText(rel, text);
                else TextActivity.open(ServerService.this, text, null);
            }
        });
    }

    @Override public void onShow(final String rel) {
        main.post(new Runnable() {
            public void run() {
                WebServer.Listener l = ui;
                if (l != null) { l.onShow(rel); return; }
                Intent i = new Intent(ServerService.this, MainActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                i.putExtra("show", rel);
                try { startActivity(i); } catch (Exception ignored) {}
            }
        });
    }

    @Override public void onChanged() {
        main.post(new Runnable() { public void run() { WebServer.Listener l = ui; if (l != null) l.onChanged(); } });
    }
}
