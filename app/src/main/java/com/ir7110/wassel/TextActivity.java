package com.ir7110.wassel;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Patterns;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.util.regex.Matcher;

/** Shows a text / link sent from the phone. If it has a link: one button to open it. */
public class TextActivity extends Activity {

    public static void open(Context c, String text, String path) {
        Intent i = new Intent(c, TextActivity.class);
        if (text != null) i.putExtra("text", text.length() > 200000 ? text.substring(0, 200000) : text);
        if (path != null) i.putExtra("path", path);
        if (!(c instanceof Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(i);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        render(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        render(intent);
    }

    private void render(Intent in) {
        String title = "📝 رسالة من الجوال";
        String text = in.getStringExtra("text");
        String path = in.getStringExtra("path");
        if (text == null && path != null) {
            File f = new File(path);
            title = "📝 " + f.getName();
            text = read(f);
        }
        if (text == null) text = "";

        float d = getResources().getDisplayMetrics().density;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int p = (int) (40 * d);
        root.setPadding(p, (int) (28 * d), p, (int) (28 * d));

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(24);
        t.setTextColor(getResources().getColor(R.color.text));
        root.addView(t);

        Matcher m = Patterns.WEB_URL.matcher(text);
        if (m.find()) {
            String url = m.group();
            if (!url.startsWith("http://") && !url.startsWith("https://")) url = "https://" + url;
            final String fu = url;
            Button btn = new Button(this, null, 0, R.style.Btn);
            btn.setText("🔗 افتحي الرابط");
            btn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(fu)));
                    } catch (Exception e) {
                        Toast.makeText(TextActivity.this, "ما فيه متصفح أو تطبيق يفتح الرابط بالتلفزيون", Toast.LENGTH_LONG).show();
                    }
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = (int) (14 * d);
            root.addView(btn, lp);
            btn.requestFocus();
        }

        ScrollView sv = new ScrollView(this);
        sv.setFocusable(true);
        TextView body = new TextView(this);
        body.setText(text);
        body.setTextSize(22);
        body.setLineSpacing(0, 1.3f);
        body.setTextColor(getResources().getColor(R.color.text));
        body.setTextIsSelectable(false);
        sv.addView(body);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        lp2.topMargin = (int) (18 * d);
        root.addView(sv, lp2);
        setContentView(root);
    }

    private static String read(File f) {
        try {
            FileInputStream in = new FileInputStream(f);
            try {
                byte[] b = new byte[(int) Math.min(f.length(), 2 * 1024 * 1024)];
                int off = 0, n;
                while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) off += n;
                return new String(b, 0, off, "UTF-8");
            } finally {
                in.close();
            }
        } catch (Exception e) {
            return "ما قدرت أقرأ الملف";
        }
    }
}
