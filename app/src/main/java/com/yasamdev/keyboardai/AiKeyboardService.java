package com.yasamdev.keyboardai;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Keyboard AI: QWERTY biasa + bar AI (Tanya, Balas, Scan) yang memakai backend apk-ai. */
public class AiKeyboardService extends InputMethodService {
    private static final int BG = Color.parseColor("#12142B");
    private static final int KEY = Color.parseColor("#2A2E55");
    private static final int KEY_SPECIAL = Color.parseColor("#3B4180");
    private static final int ACCENT = Color.parseColor("#7C5CFF");

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private LinearLayout root, keysBox;
    private TextView result;
    private Button insertBtn;
    private boolean shift = false, symbols = false, busy = false;
    private String pending = "";
    private int pendingDeleteLen = 0;

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override public View onCreateInputView() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(4), dp(4), dp(4), dp(6));

        // Baris tombol AI
        LinearLayout ai = row();
        ai.addView(aiButton("Tanya AI", v -> actionAsk()));
        ai.addView(aiButton("Balas", v -> actionReply()));
        ai.addView(aiButton("Scan Soal", v -> actionScan()));
        root.addView(ai);

        // Hasil AI
        ScrollView sv = new ScrollView(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, dp(84));
        slp.setMargins(dp(2), dp(4), dp(2), dp(2));
        sv.setLayoutParams(slp);
        sv.setBackground(round(Color.parseColor("#1B1F40"), 10));
        result = new TextView(this);
        result.setTextColor(Color.WHITE);
        result.setTextSize(14);
        result.setPadding(dp(10), dp(8), dp(10), dp(8));
        result.setText(Prefs.ready(this)
                ? "Ketik pertanyaan lalu tekan Tanya AI, atau tekan Balas / Scan Soal untuk membaca layar."
                : "Buka aplikasi Yasam Keyboard AI dulu untuk mengisi alamat server dan key.");
        sv.addView(result);
        root.addView(sv);

        insertBtn = new Button(this);
        insertBtn.setText("Sisipkan jawaban");
        insertBtn.setAllCaps(false);
        insertBtn.setTextColor(Color.WHITE);
        insertBtn.setBackground(round(ACCENT, 10));
        insertBtn.setVisibility(View.GONE);
        insertBtn.setOnClickListener(v -> insertPending());
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-1, dp(40));
        ilp.setMargins(dp(2), dp(2), dp(2), dp(2));
        root.addView(insertBtn, ilp);

        keysBox = new LinearLayout(this);
        keysBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(keysBox);
        buildKeys();
        return root;
    }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        shift = false;
        if (keysBox != null) buildKeys();
    }

    // ---------- Tombol AI ----------

    private void actionAsk() {
        if (!ready()) return;
        InputConnection ic = getCurrentInputConnection();
        CharSequence before = ic == null ? null : ic.getTextBeforeCursor(1000, 0);
        final String q = before == null ? "" : before.toString().trim();
        if (q.isEmpty()) { show("Ketik pertanyaan di kolom teks dulu, lalu tekan Tanya AI.", false); return; }
        final int delLen = before.length();
        run("Menunggu jawaban AI...", () -> Api.chat(Prefs.server(this), Prefs.key(this), q), delLen);
    }

    private void actionReply() {
        if (!ready()) return;
        String screen = "";
        ScreenReaderService s = ScreenReaderService.instance;
        if (s != null) screen = s.readScreenText();
        if (screen.length() < 3) screen = clipboardText();
        if (screen.length() < 3) {
            show("Tidak ada teks yang bisa dibaca. Aktifkan 'Yasam Keyboard AI - Pembaca Layar' di Aksesibilitas, atau salin pesan lawan bicara dulu.", false);
            return;
        }
        if (screen.length() > 1500) screen = screen.substring(screen.length() - 1500);
        InputConnection ic = getCurrentInputConnection();
        CharSequence typed = ic == null ? null : ic.getTextBeforeCursor(300, 0);
        final String hint = typed == null ? "" : typed.toString().trim();
        final String prompt = "Di bawah ini teks dari layar sebuah percakapan. Buat SATU balasan chat yang singkat, natural, dan sopan "
                + "untuk pesan terakhir lawan bicara, dalam bahasa yang sama dengan percakapan. Tulis hanya isi balasannya, tanpa tanda kutip atau penjelasan."
                + (hint.isEmpty() ? "" : " Maksud balasan saya: " + hint + ".")
                + "\n\n<<<LAYAR\n" + screen + "\nLAYAR>>>";
        run("Menyusun balasan...", () -> Api.chat(Prefs.server(this), Prefs.key(this), prompt), hint.length());
    }

    private void actionScan() {
        if (!ready()) return;
        ScreenReaderService s = ScreenReaderService.instance;
        if (s == null) {
            show("Aktifkan 'Yasam Keyboard AI - Pembaca Layar' di Pengaturan > Aksesibilitas dulu.", false);
            return;
        }
        final String text = s.readScreenText();
        final boolean vip = Prefs.isVip(this);
        if (text.length() >= 60 || !vip) {
            if (text.length() < 20) {
                show(vip ? "Teks soal tidak terbaca." : "Teks soal tidak terbaca. Membaca soal dari gambar khusus VIP.", false);
                return;
            }
            run("Memindai soal...", () -> Api.solve(Prefs.server(this), Prefs.key(this), text, null), 0);
            return;
        }
        // VIP + teks sedikit: kemungkinan soal berupa gambar. Sembunyikan keyboard dulu agar tidak ikut terpotret.
        show("Memotret layar...", false);
        hideWindow();
        ui.postDelayed(() -> s.takeShot(img -> {
            showWindow(true);
            if (img == null) {
                ui.postDelayed(() -> show("Gagal memotret layar (butuh Android 11+).", false), 300);
                return;
            }
            ui.postDelayed(() -> run("Membaca soal dari gambar...", () -> Api.solve(Prefs.server(this), Prefs.key(this), text, img), 0), 300);
        }), 700);
    }

    private interface Job { String call() throws Exception; }

    private void run(String loading, Job job, int deleteLen) {
        if (busy) return;
        busy = true;
        show(loading, false);
        io.execute(() -> {
            String out; boolean ok = true;
            try { out = job.call(); if (out == null || out.trim().isEmpty()) { out = "AI tidak mengirim jawaban."; ok = false; } }
            catch (Exception e) { out = e.getMessage() == null ? "Terjadi kesalahan." : e.getMessage(); ok = false; }
            final String fOut = out; final boolean fOk = ok;
            ui.post(() -> {
                busy = false;
                pending = fOk ? fOut : "";
                pendingDeleteLen = deleteLen;
                show(fOut, fOk);
            });
        });
    }

    private boolean ready() {
        if (!Prefs.ready(this)) { show("Buka aplikasi Yasam Keyboard AI dulu untuk mengisi alamat server dan key.", false); return false; }
        if (busy) return false;
        return true;
    }

    private void show(String text, boolean canInsert) {
        if (result == null) return;
        result.setText(text);
        insertBtn.setVisibility(canInsert ? View.VISIBLE : View.GONE);
    }

    private void insertPending() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || pending.isEmpty()) return;
        ic.beginBatchEdit();
        if (pendingDeleteLen > 0) ic.deleteSurroundingText(pendingDeleteLen, 0);
        ic.commitText(pending, 1);
        ic.endBatchEdit();
        pending = "";
        pendingDeleteLen = 0;
        insertBtn.setVisibility(View.GONE);
    }

    private String clipboardText() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData d = cm.getPrimaryClip();
            if (d != null && d.getItemCount() > 0) {
                CharSequence t = d.getItemAt(0).coerceToText(this);
                if (t != null) return t.toString().trim();
            }
        } catch (Exception ignored) { }
        return "";
    }

    // ---------- Keyboard ----------

    private static final String[] L1 = {"q","w","e","r","t","y","u","i","o","p"};
    private static final String[] L2 = {"a","s","d","f","g","h","j","k","l"};
    private static final String[] L3 = {"z","x","c","v","b","n","m"};
    private static final String[] S1 = {"1","2","3","4","5","6","7","8","9","0"};
    private static final String[] S2 = {"@","#","$","%","&","-","+","(",")"};
    private static final String[] S3 = {"*","\"","'",":",";","!","?"};

    private void buildKeys() {
        keysBox.removeAllViews();
        keysBox.addView(charRow(symbols ? S1 : L1));
        keysBox.addView(charRow(symbols ? S2 : L2));
        LinearLayout r3 = row();
        r3.addView(special(symbols ? "=" : (shift ? "SHIFT" : "shift"), 1.4f, v -> {
            if (!symbols) { shift = !shift; buildKeys(); }
        }));
        for (String k : (symbols ? S3 : L3)) r3.addView(charKey(k));
        Button del = special("DEL", 1.4f, null);
        del.setOnTouchListener(new RepeatDelete());
        r3.addView(del);
        keysBox.addView(r3);
        LinearLayout r4 = row();
        r4.addView(special(symbols ? "ABC" : "123", 1.4f, v -> { symbols = !symbols; shift = false; buildKeys(); }));
        r4.addView(special("Ganti", 1.2f, v -> switchKeyboard()));
        r4.addView(charKeyText(",", 1f));
        Button space = special("spasi", 4f, v -> commit(" "));
        r4.addView(space);
        r4.addView(charKeyText(".", 1f));
        r4.addView(special("ENTER", 1.6f, v -> enter()));
        keysBox.addView(r4);
    }

    private LinearLayout charRow(String[] keys) {
        LinearLayout r = row();
        for (String k : keys) r.addView(charKey(k));
        return r;
    }

    private Button charKey(String k) { return charKeyText(shift && !symbols ? k.toUpperCase() : k, 1f); }

    private Button charKeyText(String label, float weight) {
        Button b = keyButton(label, KEY, weight);
        b.setOnClickListener(v -> {
            commit(label);
            if (shift && !symbols) { shift = false; buildKeys(); }
        });
        return b;
    }

    private Button special(String label, float weight, View.OnClickListener l) {
        Button b = keyButton(label, KEY_SPECIAL, weight);
        if (l != null) b.setOnClickListener(l);
        b.setTextSize(12);
        return b;
    }

    private Button keyButton(String label, int color, float weight) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(17);
        b.setTypeface(Typeface.DEFAULT);
        b.setPadding(0, 0, 0, 0);
        b.setBackground(round(color, 8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(46), weight);
        lp.setMargins(dp(2), dp(3), dp(2), dp(3));
        b.setLayoutParams(lp);
        return b;
    }

    private Button aiButton(String label, View.OnClickListener l) {
        Button b = keyButton(label, ACCENT, 1f);
        b.setTextSize(13);
        b.setOnClickListener(l);
        return b;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER);
        return r;
    }

    private GradientDrawable round(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private void commit(String s) {
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.commitText(s, 1);
    }

    private void enter() {
        InputConnection ic = getCurrentInputConnection();
        EditorInfo ei = getCurrentInputEditorInfo();
        if (ic == null) return;
        int action = ei == null ? EditorInfo.IME_ACTION_NONE : (ei.imeOptions & EditorInfo.IME_MASK_ACTION);
        boolean multiline = ei != null && (ei.inputType & android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0;
        if (!multiline && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(action);
        } else {
            ic.commitText("\n", 1);
        }
    }

    private void deleteOne() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        CharSequence sel = ic.getSelectedText(0);
        if (sel != null && sel.length() > 0) ic.commitText("", 1);
        else ic.deleteSurroundingText(1, 0);
    }

    private void switchKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showInputMethodPicker();
    }

    /** Tahan DEL untuk menghapus terus. */
    private final class RepeatDelete implements View.OnTouchListener {
        private final Runnable loop = new Runnable() {
            @Override public void run() { deleteOne(); ui.postDelayed(this, 60); }
        };
        @Override public boolean onTouch(View v, MotionEvent e) {
            switch (e.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    v.setPressed(true);
                    deleteOne();
                    ui.postDelayed(loop, 400);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.setPressed(false);
                    ui.removeCallbacks(loop);
                    return true;
            }
            return false;
        }
    }
}
