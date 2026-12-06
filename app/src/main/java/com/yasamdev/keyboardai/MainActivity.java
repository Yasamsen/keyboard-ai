package com.yasamdev.keyboardai;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Layar pembuka: hanya petunjuk mengaktifkan Aksesibilitas. Server dan key sudah tertanam saat build. */
public class MainActivity extends Activity {
    private TextView status;

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(Color.parseColor("#0F1226"));
        col.setPadding(dp(24), dp(56), dp(24), dp(24));

        TextView title = text("Yasam AI", 26, "#EAEAFF", true);
        col.addView(title);
        col.addView(text("Tombol Y melayang akan muncul di atas semua aplikasi setelah izin Aksesibilitas diaktifkan.", 14, "#9AA0D6", false));
        status = text("", 15, "#34D399", true);
        status.setPadding(0, dp(18), 0, dp(10));
        col.addView(status);

        Button open = new Button(this);
        open.setText("Buka pengaturan Aksesibilitas");
        open.setAllCaps(false);
        open.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        col.addView(open);

        col.addView(text("Pilih \"Yasam AI\" lalu aktifkan. Jika tombolnya abu-abu (Android 13+): Info aplikasi > titik tiga > Izinkan setelan terbatas.", 13, "#9AA0D6", false));
        setContentView(col);
    }

    @Override protected void onResume() {
        super.onResume();
        boolean on = ScreenReaderService.instance != null;
        status.setText(on ? "Aktif. Tombol Y sudah tampil di layar." : "Belum aktif.");
        status.setTextColor(Color.parseColor(on ? "#34D399" : "#FBBF24"));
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
