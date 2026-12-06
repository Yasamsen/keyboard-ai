package com.yasamdev.keyboardai;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Layar pengaturan: alamat server, key, dan tombol untuk mengaktifkan keyboard serta pembaca layar. */
public class MainActivity extends Activity {
    private EditText serverIn, keyIn;
    private TextView status;
    private Button saveBtn;

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.parseColor("#12142B"));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(36), dp(20), dp(24));
        sv.addView(col);

        col.addView(text("Yasam Keyboard AI", 24, true));
        col.addView(text("Keyboard dengan Tanya AI, Balas otomatis, dan Scan Soal. Memakai server Yasam AI yang sama dengan aplikasi apk-ai.", 14, false));

        col.addView(label("1. Alamat server"));
        serverIn = input("https://domain-kamu.vercel.app", false);
        serverIn.setText(Prefs.server(this));
        col.addView(serverIn);

        col.addView(label("2. Key akses (VIP atau user)"));
        keyIn = input("Masukkan key", true);
        keyIn.setText(Prefs.key(this));
        col.addView(keyIn);

        saveBtn = button("Simpan & cek key", v -> save());
        col.addView(saveBtn);
        status = text(Prefs.ready(this) ? "Tersimpan. Tingkatan: " + Prefs.tier(this).toUpperCase() : "Belum tersimpan.", 14, false);
        col.addView(status);

        col.addView(label("3. Aktifkan keyboard"));
        col.addView(button("Buka pengaturan keyboard", v -> startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))));
        col.addView(button("Pilih keyboard aktif", v -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showInputMethodPicker();
        }));

        col.addView(label("4. Aktifkan pembaca layar (untuk Balas & Scan)"));
        col.addView(text("Pembaca layar hanya membaca saat Anda menekan Balas atau Scan Soal. Di Aksesibilitas pilih \"Yasam Keyboard AI - Pembaca Layar\" lalu aktifkan.", 13, false));
        col.addView(button("Buka pengaturan aksesibilitas", v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))));

        col.addView(label("Catatan"));
        col.addView(text("VIP: scan tanpa antrean dan bisa membaca soal berupa gambar (butuh Android 11+). User biasa: ada jeda antrean dari server dan scan hanya dari teks layar.", 13, false));
        setContentView(sv);
    }

    private void save() {
        final String server = Api.normalize(serverIn.getText().toString());
        final String key = keyIn.getText().toString().trim();
        if (server.isEmpty() || key.isEmpty()) { Toast.makeText(this, "Isi alamat server dan key.", Toast.LENGTH_SHORT).show(); return; }
        saveBtn.setEnabled(false);
        status.setText("Memeriksa key...");
        new Thread(() -> {
            String msg; String tier = null;
            try { tier = Api.verify(server, key); msg = "Key benar. Tingkatan: " + tier.toUpperCase(); }
            catch (Exception e) { msg = e.getMessage() == null ? "Gagal memeriksa key." : e.getMessage(); }
            final String fMsg = msg; final String fTier = tier;
            runOnUiThread(() -> {
                saveBtn.setEnabled(true);
                if (fTier != null) Prefs.save(this, server, key, fTier);
                status.setText(fMsg);
            });
        }).start();
    }

    private TextView text(String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(Color.WHITE);
        if (bold) t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setPadding(0, dp(6), 0, dp(6));
        return t;
    }

    private TextView label(String s) {
        TextView t = text(s, 15, true);
        t.setTextColor(Color.parseColor("#B9A8FF"));
        t.setPadding(0, dp(18), 0, dp(4));
        return t;
    }

    private EditText input(String hint, boolean secret) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(Color.GRAY);
        e.setTextColor(Color.WHITE);
        e.setSingleLine(true);
        e.setInputType(secret ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD)
                : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI));
        return e;
    }

    private Button button(String s, android.view.View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }
}
