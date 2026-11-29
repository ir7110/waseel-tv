package com.ir7110.wassel;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class FileAdapter extends BaseAdapter {
    private final Context ctx;
    private final LayoutInflater inf;
    private final ThumbLoader thumbs;
    private final SimpleDateFormat df = new SimpleDateFormat("d/M/yyyy", Locale.US);
    private List<File> items = new ArrayList<>();
    private boolean showFolder;
    private boolean useThumbs = true;

    public FileAdapter(Context c) {
        ctx = c;
        inf = LayoutInflater.from(c);
        thumbs = new ThumbLoader(c);
    }

    public void set(List<File> list, boolean showFolder, boolean useThumbs) {
        this.items = list;
        this.showFolder = showFolder;
        this.useThumbs = useThumbs;
        notifyDataSetChanged();
    }

    public List<File> all() { return items; }

    public void clearCache() { thumbs.clear(); }

    @Override public int getCount() { return items.size(); }
    @Override public File getItem(int p) { return items.get(p); }
    @Override public long getItemId(int p) { return p; }

    static class H { TextView icon, name, meta; ImageView thumb; }

    @Override
    public View getView(int pos, View v, ViewGroup parent) {
        H h;
        if (v == null) {
            v = inf.inflate(R.layout.item_file, parent, false);
            h = new H();
            h.icon = v.findViewById(R.id.icon);
            h.thumb = v.findViewById(R.id.thumb);
            h.name = v.findViewById(R.id.name);
            h.meta = v.findViewById(R.id.meta);
            View frame = v.findViewById(R.id.frame);
            frame.setClipToOutline(true);
            v.setTag(h);
        } else {
            h = (H) v.getTag();
        }
        File f = items.get(pos);
        String kind = Storage.kind(f);
        h.icon.setText(Storage.icon(kind));
        h.name.setText(f.getName());
        String meta;
        if (f.isDirectory()) {
            String[] kids = f.list();
            meta = "مجلد · " + (kids == null ? 0 : kids.length);
        } else {
            meta = Storage.human(f.length()) + " · " + df.format(new Date(f.lastModified()));
            if (showFolder) {
                File p = f.getParentFile();
                if (p != null && !Storage.isRoot(ctx, p)) meta = p.getName() + " · " + meta;
            }
        }
        h.meta.setText(meta);
        h.thumb.setScaleType(kind.equals("apk") ? ImageView.ScaleType.CENTER_INSIDE : ImageView.ScaleType.CENTER_CROP);
        if (useThumbs) thumbs.load(f, kind, h.thumb);
        else { h.thumb.setTag(null); h.thumb.setImageDrawable(null); }
        return v;
    }
}
