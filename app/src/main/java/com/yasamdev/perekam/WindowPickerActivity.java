package com.yasamdev.perekam;

import android.app.Activity;
import android.app.ActivityOptions;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Pilih aplikasi lalu buka sebagai jendela kecil melayang (butuh mode jendela bebas/freeform aktif di HP). */
public class WindowPickerActivity extends Activity {
    private static final class App { String label, pkg; android.graphics.drawable.Drawable icon; }

    private final List<App> all = new ArrayList<>(), shown = new ArrayList<>();
    private BaseAdapter adapter;
    private SharedPreferences sp;
    private final TextView[] sizeBtns = new TextView[3];

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    static boolean freeformReady(android.content.Context c) {
        boolean feat = c.getPackageManager().hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT);
        int g = 0;
        try { g = Settings.Global.getInt(c.getContentResolver(), "enable_freeform_support", 0); } catch (Exception ignored) { }
        return feat || g == 1;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        sp = getSharedPreferences("pos", MODE_PRIVATE);
        PackageManager pm = getPackageManager();
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for (ResolveInfo ri : pm.queryIntentActivities(q, 0)) {
            if (ri.activityInfo.packageName.equals(getPackageName())) continue;
            App a = new App();
            a.label = String.valueOf(ri.loadLabel(pm));
            a.pkg = ri.activityInfo.packageName;
            a.icon = ri.loadIcon(pm);
            all.add(a);
        }
        Collections.sort(all, (x, y) -> x.label.compareToIgnoreCase(y.label));
        shown.addAll(all);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(Color.parseColor("#202124"));
        col.setPadding(dp(16), dp(40), dp(16), dp(8));

        col.addView(label("Buka sebagai jendela melayang", 20, "#E8EAED", true));
        if (!freeformReady(this)) {
            TextView w = label("Mode jendela bebas belum aktif di HP ini, jadi aplikasi akan terbuka layar penuh. Aktifkan lewat Opsi Pengembang (lihat layar utama Perekam Layar).", 12.5f, "#FDD663", false);
            col.addView(w);
        }

        LinearLayout sizes = new LinearLayout(this);
        sizes.setOrientation(LinearLayout.HORIZONTAL);
        String[] names = {"Kecil", "Sedang", "Besar"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView t = new TextView(this);
            t.setText(names[i]);
            t.setGravity(Gravity.CENTER);
            t.setTextSize(14);
            t.setPadding(0, dp(9), 0, dp(9));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            lp.setMargins(dp(3), dp(8), dp(3), dp(8));
            t.setLayoutParams(lp);
            t.setOnClickListener(v -> { sp.edit().putInt("size", idx).apply(); paintSizes(); });
            sizeBtns[i] = t;
            sizes.addView(t);
        }
        col.addView(sizes);
        paintSizes();

        EditText search = new EditText(this);
        search.setHint("Cari aplikasi");
        search.setHintTextColor(Color.parseColor("#9AA0A6"));
        search.setTextColor(Color.WHITE);
        search.setSingleLine(true);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b2, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b2, int c) { }
            @Override public void afterTextChanged(Editable e) {
                String f = e.toString().toLowerCase(Locale.getDefault()).trim();
                shown.clear();
                for (App a : all) if (f.isEmpty() || a.label.toLowerCase(Locale.getDefault()).contains(f)) shown.add(a);
                adapter.notifyDataSetChanged();
            }
        });
        col.addView(search);

        ListView list = new ListView(this);
        list.setDivider(null);
        adapter = new BaseAdapter() {
            @Override public int getCount() { return shown.size(); }
            @Override public Object getItem(int i) { return shown.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View v, ViewGroup p) {
                LinearLayout row = new LinearLayout(WindowPickerActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(4), dp(8), dp(4), dp(8));
                ImageView iv = new ImageView(WindowPickerActivity.this);
                iv.setImageDrawable(shown.get(i).icon);
                row.addView(iv, new LinearLayout.LayoutParams(dp(40), dp(40)));
                TextView t = new TextView(WindowPickerActivity.this);
                t.setText(shown.get(i).label);
                t.setTextColor(Color.parseColor("#E8EAED"));
                t.setTextSize(16);
                t.setPadding(dp(14), 0, 0, 0);
                row.addView(t);
                return row;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, pos, id) -> launchFloating(shown.get(pos).pkg));
        col.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(col);
    }

    private void paintSizes() {
        int sel = sp.getInt("size", 1);
        for (int i = 0; i < 3; i++) {
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(10));
            g.setColor(Color.parseColor(i == sel ? "#8AB4F8" : "#3C4043"));
            sizeBtns[i].setBackground(g);
            sizeBtns[i].setTextColor(Color.parseColor(i == sel ? "#202124" : "#E8EAED"));
        }
    }

    private void launchFloating(String pkg) {
        Intent launch = getPackageManager().getLaunchIntentForPackage(pkg);
        if (launch == null) { Toast.makeText(this, "Aplikasi tidak bisa dibuka.", Toast.LENGTH_SHORT).show(); return; }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
        int sw = getResources().getDisplayMetrics().widthPixels, sh = getResources().getDisplayMetrics().heightPixels;
        float[][] f = {{0.62f, 0.38f}, {0.82f, 0.55f}, {0.94f, 0.76f}};
        float[] sz = f[Math.max(0, Math.min(2, sp.getInt("size", 1)))];
        int w = Math.round(sw * sz[0]), h = Math.round(sh * sz[1]);
        int left = (sw - w) / 2, top = dp(48);
        ActivityOptions opts = ActivityOptions.makeBasic();
        opts.setLaunchBounds(new Rect(left, top, left + w, top + h));
        try {
            startActivity(launch, opts.toBundle());
            if (!freeformReady(this)) Toast.makeText(this, "Dibuka layar penuh: mode jendela bebas belum aktif.", Toast.LENGTH_LONG).show();
            finish();
        } catch (Exception e) {
            Toast.makeText(this, "Gagal membuka aplikasi.", Toast.LENGTH_SHORT).show();
        }
    }

    private TextView label(String s, float sp, String color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(Color.parseColor(color));
        if (bold) t.setTypeface(null, Typeface.BOLD);
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }
}
