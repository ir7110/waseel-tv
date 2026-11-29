package com.ir7110.wassel;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaScannerConnection;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Tiny hand-written HTTP server (no libraries). Files are streamed straight to disk
 * in 64 KB chunks, so even multi-GB videos use almost no RAM.
 */
public class WebServer {

    public interface Listener {
        void onUploadStart(String name, long size);
        void onUploadProgress(String name, long done, long total);
        void onUploadDone(String rel, String name);
        void onUploadFailed(String name, String why);
        void onText(String rel, String text);
        void onShow(String rel);
        void onChanged();
    }

    private final Context ctx;
    private final Listener listener;
    private volatile String token;
    private ServerSocket server;
    private volatile boolean running;
    private int port = -1;
    private final ExecutorService pool =
            new ThreadPoolExecutor(0, 8, 30, TimeUnit.SECONDS, new SynchronousQueue<Runnable>(),
                    new ThreadPoolExecutor.CallerRunsPolicy());
    private byte[] indexHtml, lockedHtml;

    public WebServer(Context ctx, String token, Listener l) {
        this.ctx = ctx.getApplicationContext();
        this.token = token;
        this.listener = l;
    }

    public void setToken(String t) { token = t; }
    public int getPort() { return port; }

    public synchronized int start(int preferred) throws IOException {
        IOException last = null;
        for (int p = preferred; p < preferred + 20 && server == null; p++) {
            try {
                ServerSocket s = new ServerSocket();
                s.setReuseAddress(true);
                s.bind(new InetSocketAddress(p), 50);
                server = s;
                port = p;
            } catch (IOException e) {
                last = e;
            }
        }
        if (server == null) throw last != null ? last : new IOException("no free port");
        running = true;
        Thread t = new Thread(new Runnable() {
            @Override public void run() { acceptLoop(); }
        }, "waseel-accept");
        t.setDaemon(true);
        t.start();
        return port;
    }

    public synchronized void stop() {
        running = false;
        try { if (server != null) server.close(); } catch (IOException ignored) {}
        pool.shutdownNow();
    }

    private void acceptLoop() {
        while (running) {
            try {
                final Socket s = server.accept();
                pool.execute(new Runnable() {
                    @Override public void run() { serve(s); }
                });
            } catch (Exception e) {
                if (!running) break;
            }
        }
    }

    // ------------------------------------------------------------------ request parsing

    static class Req {
        String method, path;
        final Map<String, String> q = new HashMap<>();
        final Map<String, String> h = new HashMap<>();
        InputStream in;
        long len = -1;
    }

    private void serve(Socket s) {
        try {
            s.setSoTimeout(90000);
            s.setTcpNoDelay(true);
            InputStream in = new BufferedInputStream(s.getInputStream(), 64 * 1024);
            OutputStream out = new BufferedOutputStream(s.getOutputStream(), 64 * 1024);
            String line = readLine(in);
            if (line == null || line.isEmpty()) return;
            String[] parts = line.split(" ");
            if (parts.length < 2) return;
            Req r = new Req();
            r.method = parts[0].toUpperCase(Locale.US);
            r.in = in;
            String target = parts[1];
            int qi = target.indexOf('?');
            r.path = decode(qi >= 0 ? target.substring(0, qi) : target);
            if (qi >= 0) parseQuery(target.substring(qi + 1), r.q);
            String hl;
            int count = 0;
            while ((hl = readLine(in)) != null && !hl.isEmpty() && count++ < 100) {
                int c = hl.indexOf(':');
                if (c > 0) r.h.put(hl.substring(0, c).trim().toLowerCase(Locale.US), hl.substring(c + 1).trim());
            }
            String cl = r.h.get("content-length");
            if (cl != null) {
                try { r.len = Long.parseLong(cl); } catch (NumberFormatException ignored) {}
            }
            try {
                route(r, out);
            } catch (Exception e) {
                try { json(out, 500, err(e.getMessage() == null ? "خطأ" : e.getMessage())); } catch (Exception ignored) {}
            }
            out.flush();
        } catch (Exception ignored) {
        } finally {
            try { s.close(); } catch (IOException ignored) {}
        }
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(128);
        int c;
        boolean any = false;
        while ((c = in.read()) != -1) {
            any = true;
            if (c == '\n') break;
            if (c != '\r') b.write(c);
            if (b.size() > 16384) throw new IOException("line too long");
        }
        if (!any) return null;
        return b.toString("UTF-8");
    }

    private static void parseQuery(String qs, Map<String, String> m) {
        for (String kv : qs.split("&")) {
            if (kv.isEmpty()) continue;
            int e = kv.indexOf('=');
            String k = e >= 0 ? kv.substring(0, e) : kv;
            String v = e >= 0 ? kv.substring(e + 1) : "";
            m.put(decode(k), decode(v));
        }
    }

    private static String decode(String s) {
        try { return URLDecoder.decode(s, "UTF-8"); } catch (Exception e) { return s; }
    }

    private static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8").replace("+", "%20"); } catch (Exception e) { return "file"; }
    }

    private static String nz(String s) { return s == null ? "" : s; }

    // ------------------------------------------------------------------ auth + routing

    private boolean authed(Req r) {
        String t = token;
        if (t.equals(r.q.get("k"))) return true;
        if (t.equals(r.h.get("x-key"))) return true;
        String ck = r.h.get("cookie");
        if (ck != null) for (String p : ck.split(";")) if (p.trim().equals("wk=" + t)) return true;
        return false;
    }

    /** Changes need the key in a header (not just a cookie) – blocks cross-site tricks. */
    private boolean strong(Req r) {
        return "POST".equals(r.method) && token.equals(r.h.get("x-key"));
    }

    private void route(Req r, OutputStream out) throws Exception {
        String p = r.path;
        if (p.equals("/favicon.ico")) { send(out, 204, "text/plain", new byte[0], null); return; }
        if (!authed(r)) {
            if (p.equals("/")) send(out, 403, "text/html; charset=utf-8", locked(), null);
            else json(out, 401, err("الرمز تغيّر — صوّري الباركود من التلفزيون مرة ثانية"));
            return;
        }
        switch (p) {
            case "/": {
                Map<String, String> hx = new HashMap<>();
                hx.put("Set-Cookie", "wk=" + token + "; Path=/; Max-Age=31536000; SameSite=Lax");
                hx.put("Cache-Control", "no-store");
                send(out, 200, "text/html; charset=utf-8", index(), hx);
                return;
            }
            case "/api/info": info(out); return;
            case "/api/list": list(r, out); return;
            case "/api/folders": folders(out); return;
            case "/dl": download(r, out); return;
            case "/thumb": thumb(r, out); return;
        }
        if (!strong(r)) { json(out, 403, err("ممنوع")); return; }
        switch (p) {
            case "/api/upload": upload(r, out); return;
            case "/api/mkdir": mkdir(r, out); return;
            case "/api/rename": rename(r, out); return;
            case "/api/delete": delete(r, out); return;
            case "/api/move": move(r, out); return;
            case "/api/text": text(r, out); return;
            case "/api/show": show(r, out); return;
            default: json(out, 404, err("not found"));
        }
    }

    private byte[] asset(String name) throws IOException {
        InputStream in = ctx.getAssets().open(name);
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return b.toByteArray();
        } finally {
            in.close();
        }
    }

    private byte[] index() throws IOException { if (indexHtml == null) indexHtml = asset("index.html"); return indexHtml; }
    private byte[] locked() throws IOException { if (lockedHtml == null) lockedHtml = asset("locked.html"); return lockedHtml; }

    // ------------------------------------------------------------------ endpoints

    private void info(OutputStream out) throws Exception {
        File root = Storage.root(ctx);
        JSONObject o = new JSONObject();
        String name = null;
        if (Build.VERSION.SDK_INT >= 25) {
            try { name = Settings.Global.getString(ctx.getContentResolver(), "device_name"); } catch (Exception ignored) {}
        }
        if (name == null || name.isEmpty()) name = Build.MODEL;
        o.put("name", name);
        o.put("free", root.getUsableSpace());
        o.put("total", root.getTotalSpace());
        json(out, 200, o);
    }

    private void list(Req r, OutputStream out) throws Exception {
        File dir = Storage.resolve(ctx, nz(r.q.get("p")));
        if (!dir.isDirectory()) { json(out, 404, err("المجلد غير موجود")); return; }
        JSONArray arr = new JSONArray();
        for (File f : Storage.list(dir)) {
            JSONObject o = new JSONObject();
            o.put("n", f.getName());
            o.put("d", f.isDirectory());
            o.put("s", f.isDirectory() ? 0 : f.length());
            o.put("m", f.lastModified());
            o.put("k", Storage.kind(f));
            arr.put(o);
        }
        JSONObject res = new JSONObject();
        res.put("path", Storage.rel(ctx, dir));
        res.put("items", arr);
        res.put("free", dir.getUsableSpace());
        json(out, 200, res);
    }

    private void folders(OutputStream out) throws Exception {
        List<String> l = new ArrayList<>();
        Storage.folders(ctx, Storage.root(ctx), l, 0);
        JSONObject res = new JSONObject();
        res.put("folders", new JSONArray(l));
        json(out, 200, res);
    }

    private void upload(Req r, OutputStream out) throws Exception {
        if (r.len < 0) { json(out, 411, err("Content-Length مطلوب")); return; }
        String name = Storage.safeName(nz(r.q.get("n")));
        String dest = nz(r.q.get("p"));
        if (dest.equals("__auto")) dest = Storage.autoFolder(name);
        File dir = Storage.resolve(ctx, dest);
        if (!dir.isDirectory() && !dir.mkdirs()) { json(out, 500, err("ما قدرت أسوي المجلد")); return; }
        if (dir.getUsableSpace() < r.len + 20L * 1024 * 1024) {
            json(out, 507, err("المساحة في التلفزيون ما تكفي (الفاضي " + Storage.human(dir.getUsableSpace()) + ")"));
            return;
        }
        File part = new File(dir, "." + System.nanoTime() + ".part");
        String shown = name;
        listener.onUploadStart(shown, r.len);
        boolean ok = false;
        FileOutputStream fo = null;
        try {
            fo = new FileOutputStream(part);
            byte[] buf = new byte[64 * 1024];
            long left = r.len, done = 0, tick = 0;
            while (left > 0) {
                int n = r.in.read(buf, 0, (int) Math.min(buf.length, left));
                if (n < 0) throw new IOException("انقطع الاتصال");
                fo.write(buf, 0, n);
                left -= n;
                done += n;
                long now = SystemClock.uptimeMillis();
                if (now - tick > 400) { tick = now; listener.onUploadProgress(shown, done, r.len); }
            }
            fo.close();
            fo = null;
            File target;
            synchronized (WebServer.class) {
                target = Storage.unique(dir, name);
                if (!part.renameTo(target)) throw new IOException("ما قدرت أحفظ الملف");
            }
            ok = true;
            String rel = Storage.rel(ctx, target);
            try { MediaScannerConnection.scanFile(ctx, new String[]{target.getAbsolutePath()}, null, null); } catch (Exception ignored) {}
            JSONObject o = new JSONObject();
            o.put("ok", true);
            o.put("path", rel);
            o.put("name", target.getName());
            json(out, 200, o);
            listener.onUploadDone(rel, target.getName());
        } finally {
            if (fo != null) try { fo.close(); } catch (IOException ignored) {}
            if (!ok) {
                part.delete();
                listener.onUploadFailed(shown, "");
            }
        }
    }

    private void mkdir(Req r, OutputStream out) throws Exception {
        File parent = Storage.resolve(ctx, nz(r.q.get("p")));
        File d = new File(parent, Storage.safeName(nz(r.q.get("n"))));
        if (d.exists()) { json(out, 409, err("فيه شي بنفس الاسم")); return; }
        if (!d.mkdirs()) { json(out, 500, err("ما قدرت أسوي المجلد")); return; }
        listener.onChanged();
        json(out, 200, ok());
    }

    private void rename(Req r, OutputStream out) throws Exception {
        File f = Storage.resolve(ctx, nz(r.q.get("p")));
        if (Storage.isRoot(ctx, f) || !f.exists()) { json(out, 400, err("ما ينفع")); return; }
        File nf = new File(f.getParentFile(), Storage.safeName(nz(r.q.get("n"))));
        if (nf.exists()) { json(out, 409, err("فيه شي بنفس الاسم")); return; }
        if (!f.renameTo(nf)) { json(out, 500, err("ما قدرت أغيّر الاسم")); return; }
        listener.onChanged();
        json(out, 200, ok());
    }

    private void delete(Req r, OutputStream out) throws Exception {
        File f = Storage.resolve(ctx, nz(r.q.get("p")));
        if (Storage.isRoot(ctx, f) || !f.exists()) { json(out, 400, err("ما ينفع")); return; }
        Storage.deleteRec(f);
        listener.onChanged();
        json(out, 200, ok());
    }

    private void move(Req r, OutputStream out) throws Exception {
        File f = Storage.resolve(ctx, nz(r.q.get("p")));
        File to = Storage.resolve(ctx, nz(r.q.get("to")));
        if (Storage.isRoot(ctx, f) || !f.exists() || !to.isDirectory()) { json(out, 400, err("ما ينفع")); return; }
        String fc = f.getCanonicalPath(), tc = to.getCanonicalPath();
        if (tc.equals(fc) || tc.startsWith(fc + "/")) { json(out, 400, err("ما ينفع تنقلين المجلد داخل نفسه")); return; }
        if (!f.renameTo(Storage.unique(to, f.getName()))) { json(out, 500, err("ما قدرت أنقل")); return; }
        listener.onChanged();
        json(out, 200, ok());
    }

    private void text(Req r, OutputStream out) throws Exception {
        if (r.len < 0 || r.len > 1024 * 1024) { json(out, 413, err("النص طويل")); return; }
        byte[] b = new byte[(int) r.len];
        int off = 0;
        while (off < b.length) {
            int n = r.in.read(b, off, b.length - off);
            if (n < 0) break;
            off += n;
        }
        String t = new String(b, 0, off, "UTF-8").trim();
        if (t.isEmpty()) { json(out, 400, err("النص فاضي")); return; }
        File dir = Storage.resolve(ctx, "رسائل");
        dir.mkdirs();
        String nm = "رسالة " + new SimpleDateFormat("yyyy-MM-dd HH.mm.ss", Locale.US).format(new Date()) + ".txt";
        File f = Storage.unique(dir, nm);
        FileOutputStream fo = new FileOutputStream(f);
        try { fo.write(t.getBytes("UTF-8")); } finally { fo.close(); }
        String rel = Storage.rel(ctx, f);
        json(out, 200, ok());
        listener.onText(rel, t);
    }

    private void show(Req r, OutputStream out) throws Exception {
        File f = Storage.resolve(ctx, nz(r.q.get("p")));
        if (!f.exists()) { json(out, 404, err("الملف غير موجود")); return; }
        json(out, 200, ok());
        listener.onShow(Storage.rel(ctx, f));
    }

    private void download(Req r, OutputStream out) throws Exception {
        File f = Storage.resolve(ctx, nz(r.q.get("p")));
        if (!f.isFile()) { json(out, 404, err("الملف غير موجود")); return; }
        long len = f.length(), start = 0, end = len - 1;
        boolean partial = false;
        String range = r.h.get("range");
        if (range != null && range.startsWith("bytes=") && len > 0) {
            String spec = range.substring(6).split(",")[0].trim();
            int dash = spec.indexOf('-');
            try {
                if (dash == 0) {
                    start = Math.max(0, len - Long.parseLong(spec.substring(1)));
                } else if (dash > 0) {
                    start = Long.parseLong(spec.substring(0, dash));
                    String e = spec.substring(dash + 1);
                    if (!e.isEmpty()) end = Math.min(len - 1, Long.parseLong(e));
                }
                if (start > end || start >= len) {
                    Map<String, String> hx = new HashMap<>();
                    hx.put("Content-Range", "bytes */" + len);
                    send(out, 416, "text/plain", new byte[0], hx);
                    return;
                }
                partial = true;
            } catch (NumberFormatException ignored) {
                start = 0;
                end = len - 1;
            }
        }
        long count = len == 0 ? 0 : end - start + 1;
        StringBuilder hb = new StringBuilder();
        hb.append("HTTP/1.1 ").append(partial ? "206 Partial Content" : "200 OK").append("\r\n");
        hb.append("Content-Type: ").append(Storage.mime(f.getName())).append("\r\n");
        hb.append("Content-Length: ").append(count).append("\r\n");
        hb.append("Accept-Ranges: bytes\r\n");
        if (partial) hb.append("Content-Range: bytes ").append(start).append('-').append(end).append('/').append(len).append("\r\n");
        hb.append("Content-Disposition: ").append("1".equals(r.q.get("inline")) ? "inline" : "attachment")
                .append("; filename*=UTF-8''").append(enc(f.getName())).append("\r\n");
        hb.append("Connection: close\r\n\r\n");
        out.write(hb.toString().getBytes("ISO-8859-1"));
        if ("HEAD".equals(r.method) || count == 0) return;
        RandomAccessFile raf = new RandomAccessFile(f, "r");
        try {
            raf.seek(start);
            byte[] buf = new byte[64 * 1024];
            long left = count;
            while (left > 0) {
                int n = raf.read(buf, 0, (int) Math.min(buf.length, left));
                if (n < 0) break;
                out.write(buf, 0, n);
                left -= n;
            }
        } finally {
            raf.close();
        }
    }

    private void thumb(Req r, OutputStream out) throws Exception {
        File f = Storage.resolve(ctx, nz(r.q.get("p")));
        if (!f.isFile() || !"image".equals(Storage.kind(f))) { json(out, 404, err("no thumb")); return; }
        Bitmap b = ThumbLoader.decodeSampled(f.getAbsolutePath(), 160, true);
        if (b == null) { json(out, 404, err("no thumb")); return; }
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.JPEG, 70, bo);
        b.recycle();
        Map<String, String> hx = new HashMap<>();
        hx.put("Cache-Control", "max-age=86400");
        send(out, 200, "image/jpeg", bo.toByteArray(), hx);
    }

    // ------------------------------------------------------------------ responses

    private static String reason(int c) {
        switch (c) {
            case 200: return "OK";
            case 204: return "No Content";
            case 206: return "Partial Content";
            case 400: return "Bad Request";
            case 401: return "Unauthorized";
            case 403: return "Forbidden";
            case 404: return "Not Found";
            case 409: return "Conflict";
            case 411: return "Length Required";
            case 413: return "Payload Too Large";
            case 416: return "Range Not Satisfiable";
            case 507: return "Insufficient Storage";
            default: return "Error";
        }
    }

    private static void send(OutputStream out, int code, String type, byte[] body, Map<String, String> extra) throws IOException {
        StringBuilder hb = new StringBuilder("HTTP/1.1 ").append(code).append(' ').append(reason(code)).append("\r\n");
        hb.append("Content-Type: ").append(type).append("\r\n");
        hb.append("Content-Length: ").append(body.length).append("\r\n");
        hb.append("Connection: close\r\n");
        if (extra != null) for (Map.Entry<String, String> e : extra.entrySet())
            hb.append(e.getKey()).append(": ").append(e.getValue()).append("\r\n");
        hb.append("\r\n");
        out.write(hb.toString().getBytes("ISO-8859-1"));
        out.write(body);
    }

    private static void json(OutputStream out, int code, JSONObject o) throws IOException {
        Map<String, String> hx = new HashMap<>();
        hx.put("Cache-Control", "no-store");
        send(out, code, "application/json; charset=utf-8", o.toString().getBytes("UTF-8"), hx);
    }

    private static JSONObject ok() {
        JSONObject o = new JSONObject();
        try { o.put("ok", true); } catch (JSONException ignored) {}
        return o;
    }

    private static JSONObject err(String m) {
        JSONObject o = new JSONObject();
        try { o.put("ok", false); o.put("error", m); } catch (JSONException ignored) {}
        return o;
    }
}
