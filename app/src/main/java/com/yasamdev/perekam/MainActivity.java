package com.yasamdev.perekam;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Petunjuk mengaktifkan tombol melayang (Aksesibilitas). Tidak perlu izin "tampil di atas aplikasi lain". */
public class MainActivity extends Activity {
    private TextView status;

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(Color.parseColor("#202124"));
        col.setPadding(dp(24), dp(56), dp(24), dp(24));
        col.addView(text("Perekam Layar", 26, "#E8EAED", true));
        col.addView(text("Tombol melayang untuk screenshot dan rekam layar. Hasilnya langsung masuk Galeri.", 14, "#9AA0A6", false));
        status = text("", 15, "#81C995", true);
        status.setPadding(0, dp(18), 0, dp(10));
        col.addView(status);
        Button open = new Button(this);
        open.setText("Buka pengaturan Aksesibilitas");
        open.setAllCaps(false);
        open.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        col.addView(open);
        col.addView(text("Pilih \"Perekam Layar\" lalu aktifkan. Jika tombolnya abu-abu (Android 13+): Info aplikasi > titik tiga > Izinkan setelan terbatas.", 13, "#9AA0A6", false));
        col.addView(text("Screenshot: Android 9 ke atas. Rekam layar: tekan tombol rekam, izinkan, dan ketuk tombol merah untuk berhenti. Suara mikrofon ikut terekam bila diizinkan.", 13, "#9AA0A6", false));
        setContentView(col);
    }

    @Override protected void onResume() {
        super.onResume();
        boolean on = FloatService.instance != null;
        status.setText(on ? "Aktif. Tombol melayang sudah tampil." : "Belum aktif.");
        status.setTextColor(Color.parseColor(on ? "#81C995" : "#FDD663"));
    }

    private TextView text(String s, int sp, String color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(Color.parseColor(color));
        if (bold) t.setTypeface(null, Typeface.BOLD);
        t.setPadding(0, dp(6), 0, dp(6));
        return t;
    }
}
