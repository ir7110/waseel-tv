package com.ir7110.wassel;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Environment;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Where files live + small file helpers. Everything is plain java.io (fast, no extra libs). */
public final class Storage {
    private Storage() {}

    private static File root;

    private static final Set<String> IMG = set("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif");
    private static final Set<String> VID = set("mp4", "mkv", "webm", "3gp", "mov", "avi", "m4v", "ts", "flv", "wmv", "mpg", "mpeg");
    private static final Set<String> AUD = set("mp3", "m4a", "aac", "wav", "ogg", "flac", "opus", "wma", "amr");
    private static final Set<String> TXT = set("txt", "md", "json", "csv", "log", "srt", "xml", "ini", "cfg", "yml", "yaml", "m3u", "m3u8");

    private static Set<String> set(String... s) { return new HashSet<>(Arrays.asList(s)); }

    public static boolean canWritePublic(Context c) {
        if (Build.VERSION.SDK_INT < 23) return true;
        return c.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    /** Download/Waseel when allowed (stays after uninstall), otherwise the app's own folder. */
    public static synchronized File root(Context c) {
        if (root != null) return root;
        File chosen = null;
        if (canWritePublic(c)) {
            try {
                File pub = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Waseel");
                pub.mkdirs();
                File t = new File(pub, ".w");
                new FileOutputStream(t).close();
                t.delete();
                chosen = pub;
            } catch (Exception ignored) {}
        }
        if (chosen == null) {
            File base = c.getExternalFilesDir(null);
            if (base == null) base = c.getFilesDir();
            chosen = new File(base, "Waseel");
            chosen.mkdirs();
        }
        root = chosen;
        return root;
    }

    public static synchronized void reset() { root = null; }

    public static File resolve(Context c, String rel) throws IOException {
        File r = root(c);
        if (rel == null) rel = "";
        rel = rel.replace('\\', '/');
        while (rel.startsWith("/")) rel = rel.substring(1);
        File f = rel.isEmpty() ? r : new File(r, rel);
        String rc = r.getCanonicalPath();
        String fc = f.getCanonicalPath();
        if (!fc.equals(rc) && !fc.startsWith(rc + "/")) throw new IOException("bad path");
        return f;
    }

    public static boolean isRoot(Context c, File f) {
        try { return f.getCanonicalPath().equals(root(c).getCanonicalPath()); } catch (IOException e) { return false; }
    }

    public static String rel(Context c, File f) {
        try {
            String r = root(c).getCanonicalPath();
            String p = f.getCanonicalPath();
            if (p.equals(r)) return "";
            if (p.startsWith(r + "/")) return p.substring(r.length() + 1);
        } catch (IOException ignored) {}
        return f.getName();
    }

    public static String safeName(String n) {
        if (n == null) n = "";
        n = n.replaceAll("[\\\\/:*?\"<>|\\x00-\\x1F]", "_").trim();
        while (n.startsWith(".")) n = n.substring(1);
        if (n.isEmpty()) n = "ملف";
        if (n.length() > 120) {
            String e = ext(n);
            if (e.length() > 10) e = "";
            n = n.substring(0, 100) + (e.isEmpty() ? "" : "." + e);
        }
        return n;
    }

    public static File unique(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        String base = name, e = "";
        int i = name.lastIndexOf('.');
        if (i > 0) { base = name.substring(0, i); e = name.substring(i); }
        for (int k = 1; k < 10000; k++) {
            f = new File(dir, base + " (" + k + ")" + e);
            if (!f.exists()) return f;
        }
        return new File(dir, base + " " + System.currentTimeMillis() + e);
    }

    /** Folder used when the phone picks "auto (by type)". */
    public static String autoFolder(String name) {
        switch (kindOf(name)) {
            case "image": return "صور";
            case "video": return "فيديو";
            case "audio": return "صوتيات";
            case "apk": return "تطبيقات";
            default: return "ملفات";
        }
    }

    public static List<File> list(File dir) {
        List<File> out = new ArrayList<>();
        File[] fs = dir.listFiles();
        if (fs == null) return out;
        for (File f : fs) if (!f.getName().startsWith(".")) out.add(f);
        Collections.sort(out, NEWEST);
        return out;
    }

    /** All files (not folders) under dir. */
    public static void walk(File dir, List<File> out, int depth) {
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.getName().startsWith(".")) continue;
            if (f.isDirectory()) { if (depth < 6) walk(f, out, depth + 1); }
            else out.add(f);
        }
    }

    /** All folders under dir (relative paths). */
    public static void folders(Context c, File dir, List<String> out, int depth) {
        File[] fs = dir.listFiles();
        if (fs == null) return;
        Arrays.sort(fs);
        for (File f : fs) {
            if (!f.isDirectory() || f.getName().startsWith(".")) continue;
            out.add(rel(c, f));
            if (depth < 3) folders(c, f, out, depth + 1);
        }
    }

    public static final Comparator<File> NEWEST = new Comparator<File>() {
        @Override public int compare(File a, File b) {
            boolean da = a.isDirectory(), db = b.isDirectory();
            if (da != db) return da ? -1 : 1;
            return Long.compare(b.lastModified(), a.lastModified());
        }
    };

    public static boolean deleteRec(File f) {
        if (f.isDirectory()) {
            File[] fs = f.listFiles();
            if (fs != null) for (File x : fs) deleteRec(x);
        }
        return f.delete();
    }

    public static String ext(String n) {
        int i = n.lastIndexOf('.');
        return i < 0 ? "" : n.substring(i + 1).toLowerCase(Locale.US);
    }

    public static String kindOf(String name) {
        String e = ext(name);
        if (IMG.contains(e)) return "image";
        if (VID.contains(e)) return "video";
        if (AUD.contains(e)) return "audio";
        if (TXT.contains(e)) return "text";
        if (e.equals("apk")) return "apk";
        if (e.equals("pdf")) return "pdf";
        return "other";
    }

    public static String kind(File f) {
        return f.isDirectory() ? "dir" : kindOf(f.getName());
    }

    public static String mime(String name) {
        String e = ext(name);
        String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(e);
        if (m != null) return m;
        switch (e) {
            case "mkv": return "video/x-matroska";
            case "apk": return "application/vnd.android.package-archive";
            case "heic": return "image/heic";
            case "srt": return "text/plain";
            case "m3u": case "m3u8": return "audio/x-mpegurl";
            case "md": case "log": case "ini": case "cfg": case "yml": case "yaml": return "text/plain";
            default: return "application/octet-stream";
        }
    }

    public static String icon(String kind) {
        switch (kind) {
            case "dir": return "📁";
            case "image": return "🖼️";
            case "video": return "🎬";
            case "audio": return "🎵";
            case "apk": return "📦";
            case "text": return "📝";
            case "pdf": return "📕";
            default: return "📄";
        }
    }

    public static String human(long b) {
        if (b < 1024) return b + " B";
        double v = b / 1024.0;
        if (v < 1024) return String.format(Locale.US, "%.0f KB", v);
        v /= 1024;
        if (v < 1024) return String.format(Locale.US, "%.1f MB", v);
        return String.format(Locale.US, "%.2f GB", v / 1024);
    }
}
