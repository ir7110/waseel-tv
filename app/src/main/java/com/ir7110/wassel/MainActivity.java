package com.ir7110.wassel;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity implements WebServer.Listener {

    static final int DLG = android.R.style.Theme_Material_Dialog_Alert;
    private static final String[] SORTS = {"الأحدث", "الاسم", "الحجم"};
    private static final String[] TITLES = {"", "🕘 آخر اللي وصل", "🖼️ كل الصور", "🎬 الفيديو والصوت", "📄 الملفات والتطبيقات"};
    private static final String EMPTY = "ما وصل شي للحين 📲\nصوّري الباركود بجوالك وأرسلي صور أو ملفات";

    private ImageView qr;
    private TextView noNet, hint, urlText, codeText, pathText, freeText, transferText, emptyText;
    private View transferBox;
    private ProgressBar transferBar;
    private GridView grid;
    private FileAdapter adapter;
    private Button btnSort;
    private Button[] fBtns;

    private String curRel = "";
    private int filter = 1;
    private String lastUrl;
    private int active = 0;
    private final Handler h = new Handler(Looper.getMainLooper());
    private BroadcastReceiver netRx;

    private final Runnable ticker = new Runnable() {
        @Override public void run() { refreshQr(); updateFree(); h.postDelayed(this, 6000); }
    };
    private final Runnable hideTransfer = new Runnable() {
        @Override public void run() { transferBox.setVisibility(View.GONE); }
    };
    private final Runnable reloadSoon = new Runnable() {
        @Override public void run() { reload(); }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        qr = findViewById(R.id.qr);
        noNet = findViewById(R.id.noNet);
        hint = findViewById(R.id.hint);
        urlText = findViewById(R.id.url);
        codeText = findViewById(R.id.code);
        pathText = findViewById(R.id.path);
        freeText = findViewById(R.id.free);
        transferBox = findViewById(R.id.transfer);
        transferText = findViewById(R.id.transferText);
        transferBar = findViewById(R.id.transferBar);
        grid = findViewById(R.id.grid);
        emptyText = findViewById(R.id.empty);
        btnSort = findViewById(R.id.btnSort);

        adapter = new FileAdapter(this);
        grid.setAdapter(adapter);
        grid.setEmptyView(emptyText);
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) { open(adapter.getItem(pos)); }
        });
        grid.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) { options(adapter.getItem(pos)); return true; }
        });

        findViewById(R.id.btnNewFolder).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { newFolder(); }
        });
        btnSort.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Prefs.setSort(MainActivity.this, (Prefs.sort(MainActivity.this) + 1) % SORTS.length);
                updateSortText();
                reload();
            }
        });
        findViewById(R.id.btnSettings).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { settings(); }
        });
        fBtns = new Button[]{findViewById(R.id.f0), findViewById(R.id.f1), findViewById(R.id.f2), findViewById(R.id.f3), findViewById(R.id.f4)};
        for (int i = 0; i < fBtns.length; i++) {
            final int fi = i;
            fBtns[i].setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { setFilter(fi); }
            });
        }
        updateSortText();
        markFilter();
        ServerService.start(this);
        askStorage();
        handleShow(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleShow(intent);
    }

    private void handleShow(Intent i) {
        final String rel = i == null ? null : i.getStringExtra("show");
        if (rel == null) return;
        i.removeExtra("show");
        h.postDelayed(new Runnable() { @Override public void run() { onShow(rel); } }, 300);
    }

    @Override
    protected void onResume() {
        super.onResume();
        ServerService.ui = this;
        ServerService.start(this);
        active = 0;
        transferBox.setVisibility(View.GONE);
        lastUrl = null;
        refreshQr();
        reload();
        h.removeCallbacks(ticker);
        h.postDelayed(ticker, 3000);
        netRx = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                h.postDelayed(new Runnable() { @Override public void run() { refreshQr(); } }, 1500);
            }
        };
        registerReceiver(netRx, new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION));
        if (!grid.hasFocus() && adapter.getCount() > 0) grid.requestFocus();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (ServerService.ui == this) ServerService.ui = null;
        h.removeCallbacks(ticker);
        try { unregisterReceiver(netRx); } catch (Exception ignored) {}
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_LOW) adapter.clearCache();
    }

    // ------------------------------------------------------------------ QR / status

    private void refreshQr() {
        String ip = Net.localIp();
        int port = ServerService.port();
        if (ip == null || port < 0) {
            lastUrl = null;
            qr.setImageDrawable(null);
            noNet.setVisibility(View.VISIBLE);
            hint.setText(ip == null ? "التلفزيون مو متصل بالشبكة\nوصّليه بنفس الواي فاي حق الجوال" : "جاري التشغيل…");
            urlText.setText("");
            codeText.setText("");
            return;
        }
        String token = Prefs.token(this);
        String url = "http://" + ip + ":" + port + "/?k=" + token;
        if (url.equals(lastUrl)) return;
        lastUrl = url;
        Bitmap bm = QrUtil.make(url);
        if (bm != null) {
            BitmapDrawable d = new BitmapDrawable(getResources(), bm);
            d.setFilterBitmap(false); // keep QR squares sharp
            qr.setImageDrawable(d);
        }
        noNet.setVisibility(View.GONE);
        hint.setText("صوّري الباركود بكاميرا الجوال 📷\n(الجوال والتلفزيون على نفس الواي فاي)");
        urlText.setText(ip + ":" + port);
        codeText.setText("الرمز: " + token);
    }

    private void updateFree() {
        File r = Storage.root(this);
        freeText.setText("💾 الفاضي بالتلفزيون: " + Storage.human(r.getUsableSpace()));
    }

    private void updateSortText() {
        btnSort.setText("↕ الترتيب: " + SORTS[Prefs.sort(this) % SORTS.length]);
    }

    private void setFilter(int f) {
        filter = f;
        if (f == 0) curRel = "";
        markFilter();
        reload();
        grid.setSelection(0);
    }

    private void markFilter() {
        for (int i = 0; i < fBtns.length; i++) fBtns[i].setSelected(i == filter);
    }

    // ------------------------------------------------------------------ listing

    private void reload() {
        h.removeCallbacks(reloadSoon);
        File root = Storage.root(this);
        List<File> items;
        if (filter == 0) {
            File dir;
            try { dir = Storage.resolve(this, curRel); } catch (IOException e) { dir = root; curRel = ""; }
            if (!dir.isDirectory()) { dir = root; curRel = ""; }
            items = Storage.list(dir);
            pathText.setText(curRel.isEmpty() ? "📂 كل المجلدات" : "📂 " + curRel.replace("/", "  ›  "));
            emptyText.setText(curRel.isEmpty() ? EMPTY : "المجلد فاضي");
        } else {
            items = new ArrayList<>();
            Storage.walk(root, items, 0);
            Iterator<File> it = items.iterator();
            while (it.hasNext()) {
                String k = Storage.kind(it.next());
                boolean keep;
                switch (filter) {
                    case 2: keep = k.equals("image"); break;
                    case 3: keep = k.equals("video") || k.equals("audio"); break;
                    case 4: keep = !k.equals("image") && !k.equals("video") && !k.equals("audio"); break;
                    default: keep = true;
                }
                if (!keep) it.remove();
            }
            pathText.setText(TITLES[filter]);
            emptyText.setText(EMPTY);
        }
        sort(items, filter == 1 ? 0 : Prefs.sort(this));
        if (items.size() > 400) items = new ArrayList<>(items.subList(0, 400)); // keep it light
        int sel = grid.getSelectedItemPosition();
        adapter.set(items, filter != 0, Prefs.thumbs(this));
        if (sel >= 0 && sel < items.size()) grid.setSelection(sel);
        updateFree();
    }

    private static void sort(List<File> items, final int mode) {
        Collections.sort(items, new Comparator<File>() {
            @Override public int compare(File a, File b) {
                boolean da = a.isDirectory(), db = b.isDirectory();
                if (da != db) return da ? -1 : 1;
                if (mode == 1) return a.getName().compareToIgnoreCase(b.getName());
                if (mode == 2) return Long.compare(b.length(), a.length());
                return Long.compare(b.lastModified(), a.lastModified());
            }
        });
    }

    // ------------------------------------------------------------------ opening

    private void open(File f) {
        if (f == null || !f.exists()) { toast("الملف مو موجود"); reload(); return; }
        switch (Storage.kind(f)) {
            case "dir":
                filter = 0;
                markFilter();
                curRel = Storage.rel(this, f);
                reload();
                grid.setSelection(0);
                grid.requestFocus();
                break;
            case "image":
                openImage(f);
                break;
            case "video":
            case "audio":
                startActivity(new Intent(this, PlayerActivity.class).putExtra("path", f.getAbsolutePath()));
                break;
            case "text":
                if (f.length() < 2 * 1024 * 1024) TextActivity.open(this, null, f.getAbsolutePath());
                else openExternal(f);
                break;
            case "apk":
                installApk(f);
                break;
            default:
                openExternal(f);
        }
    }

    private void openImage(File f) {
        ArrayList<String> paths = new ArrayList<>();
        for (File x : adapter.all()) if ("image".equals(Storage.kind(x))) paths.add(x.getAbsolutePath());
        int idx = paths.indexOf(f.getAbsolutePath());
        if (idx < 0) {
            paths.clear();
            File p = f.getParentFile();
            if (p != null) for (File x : Storage.list(p)) if ("image".equals(Storage.kind(x))) paths.add(x.getAbsolutePath());
            idx = paths.indexOf(f.getAbsolutePath());
            if (idx < 0) { paths.add(0, f.getAbsolutePath()); idx = 0; }
        }
        ViewerActivity.open(this, paths, idx);
    }

    private void openExternal(File f) {
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(FilesProvider.uriFor(f), Storage.mime(f.getName()));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            toast("ما فيه تطبيق بالتلفزيون يفتح هذا النوع من الملفات");
        }
    }

    private void installApk(File f) {
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            toast("اسمحي لـ «وصيل» بتثبيت التطبيقات، بعدين ارجعي واضغطي على الملف مرة ثانية");
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
            } catch (Exception ignored) {}
            return;
        }
        Intent i = new Intent(Intent.ACTION_VIEW);
        if (Build.VERSION.SDK_INT >= 24) {
            i.setDataAndType(FilesProvider.uriFor(f), "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } else {
            i.setDataAndType(Uri.fromFile(f), "application/vnd.android.package-archive");
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
        } catch (Exception e) {
            toast("ما قدرت أفتح المثبّت — فعّلي «مصادر غير معروفة» من إعدادات التلفزيون");
        }
    }

    // ------------------------------------------------------------------ manage

    private void options(final File f) {
        if (f == null) return;
        String[] items = {"▶ فتح", "✏️ إعادة تسمية", "📂 نقل إلى مجلد", "🗑️ حذف", "ℹ️ معلومات"};
        new AlertDialog.Builder(this, DLG)
                .setTitle(f.getName())
                .setItems(items, (d, w) -> {
                    switch (w) {
                        case 0: open(f); break;
                        case 1: rename(f); break;
                        case 2: move(f); break;
                        case 3: confirmDelete(f); break;
                        case 4: info(f); break;
                    }
                })
                .show();
    }

    interface Cb { void on(String s); }

    private void prompt(String title, String init, final Cb cb) {
        final EditText et = new EditText(this);
        et.setSingleLine();
        et.setInputType(InputType.TYPE_CLASS_TEXT);
        et.setText(init);
        int dot = init.lastIndexOf('.');
        et.setSelection(0, dot > 0 ? dot : init.length());
        FrameLayout wrap = new FrameLayout(this);
        int p = dp(20);
        wrap.setPadding(p, dp(8), p, 0);
        wrap.addView(et);
        new AlertDialog.Builder(this, DLG)
                .setTitle(title)
                .setView(wrap)
                .setPositiveButton("حفظ", (d, w) -> {
                    String s = et.getText().toString().trim();
                    if (!s.isEmpty()) cb.on(s);
                })
                .setNegativeButton("إلغاء", null)
                .show();
        et.requestFocus();
    }

    private void newFolder() {
        prompt("📁 اسم المجلد الجديد", "", s -> {
            File dir;
            try { dir = filter == 0 ? Storage.resolve(this, curRel) : Storage.root(this); } catch (IOException e) { dir = Storage.root(this); }
            File d = new File(dir, Storage.safeName(s));
            if (d.exists()) { toast("فيه شي بنفس الاسم"); return; }
            if (d.mkdirs()) { toast("✅ انسوّى المجلد"); setFilter(0); curRel = Storage.rel(this, dir); reload(); }
            else toast("ما قدرت أسوي المجلد");
        });
    }

    private void rename(final File f) {
        prompt("✏️ الاسم الجديد", f.getName(), s -> {
            File nf = new File(f.getParentFile(), Storage.safeName(s));
            if (nf.exists()) { toast("فيه شي بنفس الاسم"); return; }
            if (f.renameTo(nf)) { toast("✅ تغيّر الاسم"); reload(); }
            else toast("ما قدرت أغيّر الاسم");
        });
    }

    private void move(final File f) {
        final List<String> dirs = new ArrayList<>();
        dirs.add("");
        Storage.folders(this, Storage.root(this), dirs, 0);
        String self = Storage.rel(this, f);
        Iterator<String> it = dirs.iterator();
        while (it.hasNext()) {
            String d = it.next();
            if (f.isDirectory() && (d.equals(self) || d.startsWith(self + "/"))) it.remove();
        }
        String[] labels = new String[dirs.size()];
        for (int i = 0; i < labels.length; i++)
            labels[i] = dirs.get(i).isEmpty() ? "🏠 الرئيسية" : "📁 " + dirs.get(i).replace("/", " › ");
        new AlertDialog.Builder(this, DLG)
                .setTitle("📂 انقلي «" + f.getName() + "» إلى:")
                .setItems(labels, (d, w) -> {
                    try {
                        File to = Storage.resolve(this, dirs.get(w));
                        if (f.renameTo(Storage.unique(to, f.getName()))) { toast("✅ انتقل"); reload(); }
                        else toast("ما قدرت أنقل");
                    } catch (IOException e) { toast("ما قدرت أنقل"); }
                })
                .show();
    }

    private void confirmDelete(final File f) {
        new AlertDialog.Builder(this, DLG)
                .setTitle("🗑️ حذف")
                .setMessage("تبين تحذفين «" + f.getName() + "»؟\nما يرجع بعد الحذف.")
                .setPositiveButton("احذف", (d, w) -> {
                    Storage.deleteRec(f);
                    toast("انحذف");
                    reload();
                })
                .setNegativeButton("لا", null)
                .show();
    }

    private void info(File f) {
        String kind = Storage.kind(f);
        String msg = "النوع: " + Storage.icon(kind) + " " + kind
                + "\nالحجم: " + (f.isDirectory() ? "-" : Storage.human(f.length()))
                + "\nالتاريخ: " + new SimpleDateFormat("yyyy/MM/dd  HH:mm", Locale.US).format(new Date(f.lastModified()))
                + "\nالمكان: " + f.getAbsolutePath();
        new AlertDialog.Builder(this, DLG).setTitle(f.getName()).setMessage(msg).setPositiveButton("تمام", null).show();
    }

    private void settings() {
        final boolean pub = Storage.canWritePublic(this);
        String[] items = {
                (Prefs.autoShow(this) ? "✅" : "⬜") + " اعرض الصور على الشاشة أول ما توصل",
                (Prefs.thumbs(this) ? "✅" : "⬜") + " صور مصغّرة للملفات (طفّيها لو الجهاز ثقيل)",
                "💾 مكان الحفظ: " + Storage.root(this).getAbsolutePath() + (pub ? "" : "  (اضغطي للسماح بمجلد Download)"),
                "🔑 غيّري الرمز (الجوالات القديمة تنفصل)",
                "⏻ إيقاف الاستقبال والخروج"
        };
        new AlertDialog.Builder(this, DLG)
                .setTitle("⚙ الإعدادات")
                .setItems(items, (d, w) -> {
                    switch (w) {
                        case 0:
                            Prefs.setAutoShow(this, !Prefs.autoShow(this));
                            settings();
                            break;
                        case 1:
                            Prefs.setThumbs(this, !Prefs.thumbs(this));
                            adapter.clearCache();
                            reload();
                            settings();
                            break;
                        case 2:
                            if (!pub) askStorage();
                            else toast("الملفات محفوظة في: " + Storage.root(this).getAbsolutePath());
                            break;
                        case 3:
                            String t = Prefs.resetToken(this);
                            ServerService.updateToken(t);
                            lastUrl = null;
                            refreshQr();
                            toast("✅ تغيّر الرمز — صوّري الباركود الجديد");
                            break;
                        case 4:
                            ServerService.stop(this);
                            finish();
                            break;
                    }
                })
                .show();
    }

    // ------------------------------------------------------------------ permissions

    private void askStorage() {
        if (Build.VERSION.SDK_INT >= 23 && !Storage.canWritePublic(this)) {
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE}, 7);
        }
    }

    @Override
    public void onRequestPermissionsResult(int rc, String[] p, int[] g) {
        File old = Storage.root(this);
        Storage.reset();
        File nw = Storage.root(this);
        if (!old.equals(nw)) {
            File[] fs = old.listFiles();
            if (fs != null) for (File f : fs) f.renameTo(Storage.unique(nw, f.getName()));
        }
        reload();
    }

    // ------------------------------------------------------------------ keys

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_MENU && grid.hasFocus()) {
            Object o = grid.getSelectedItem();
            if (o instanceof File) { options((File) o); return true; }
        }
        return super.onKeyDown(code, e);
    }

    @Override
    public void onBackPressed() {
        if (filter == 0 && !curRel.isEmpty()) {
            int i = curRel.lastIndexOf('/');
            curRel = i < 0 ? "" : curRel.substring(0, i);
            reload();
            return;
        }
        toast("وصيل باقي شغّال ويستقبل 👍 (توقفينه من الإعدادات)");
        super.onBackPressed();
    }

    // ------------------------------------------------------------------ server events (main thread)

    @Override public void onUploadStart(String name, long size) {
        active++;
        h.removeCallbacks(hideTransfer);
        transferBox.setVisibility(View.VISIBLE);
        transferText.setText("⬇️ يستقبل: " + name);
        transferBar.setProgress(0);
    }

    @Override public void onUploadProgress(String name, long done, long total) {
        transferBox.setVisibility(View.VISIBLE);
        int pct = total > 0 ? (int) (done * 100 / total) : 0;
        transferText.setText("⬇️ " + pct + "%  " + name);
        transferBar.setProgress(total > 0 ? (int) (done * 1000 / total) : 0);
    }

    @Override public void onUploadDone(String rel, String name) {
        active = Math.max(0, active - 1);
        transferText.setText("✅ وصل: " + name);
        transferBar.setProgress(1000);
        if (active == 0) h.postDelayed(hideTransfer, 2500);
        File f = null;
        try { f = Storage.resolve(this, rel); } catch (IOException ignored) {}
        if (f != null && Prefs.autoShow(this) && "image".equals(Storage.kind(f))) {
            reload();
            openImage(f);
        } else {
            // many files in a row: refresh the grid at most every ~1s
            h.removeCallbacks(reloadSoon);
            h.postDelayed(reloadSoon, 800);
        }
    }

    @Override public void onUploadFailed(String name, String why) {
        active = Math.max(0, active - 1);
        transferText.setText("❌ ما كمل: " + name);
        if (active == 0) h.postDelayed(hideTransfer, 3000);
    }

    @Override public void onText(String rel, String text) {
        reload();
        TextActivity.open(this, text, null);
    }

    @Override public void onShow(String rel) {
        try {
            File f = Storage.resolve(this, rel);
            if (f.exists()) open(f);
        } catch (IOException ignored) {}
    }

    @Override public void onChanged() {
        reload();
        refreshQr();
    }

    // ------------------------------------------------------------------ utils

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }
}
