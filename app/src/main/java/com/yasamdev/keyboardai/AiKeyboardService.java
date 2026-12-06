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
    private int cBg, cKey, cSpecial, cText, cHint, cAccent, cAccentText, cPanel, cDivider;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private LinearLayout root, keysBox, panel;
    private TextView result;
    private TextView insertBtn, closeBtn;
    private boolean shift = false, symbols = false, busy = false;
    private String pending = "";
    private int pendingDeleteLen = 0;

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void palette() {
        boolean dark = (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        if (dark) {
            cBg = Color.parseColor("#202124"); cKey = Color.parseColor("#3C4043"); cSpecial = Color.parseColor("#2D2F31");
            cText = Color.parseColor("#E8EAED"); cHint = Color.parseColor("#9AA0A6");
            cAccent = Color.parseColor("#8AB4F8"); cAccentText = Color.parseColor("#202124");
            cPanel = Color.parseColor("#2D2F31"); cDivider = Color.parseColor("#3C4043");
        } else {
            cBg = Color.parseColor("#ECEFF1"); cKey = Color.WHITE; cSpecial = Color.parseColor("#D2D6DA");
            cText = Color.parseColor("#202124"); cHint = Color.parseColor("#80868B");
            cAccent = Color.parseColor("#1A73E8"); cAccentText = Color.WHITE;
            cPanel = Color.WHITE; cDivider = Color.parseColor("#D2D6DA");
        }
    }

    @Override public View onCreateInputView() {
        palette();
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(cBg);
        root.setPadding(dp(3), 0, dp(3), dp(6));

        // Baris atas bergaya baris saran: tiga kata polos, tanpa warna mencolok.
        LinearLayout strip = row();
        strip.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(42)));
        strip.addView(stripItem("Tanya", v -> actionAsk()));
        strip.addView(divider());
        strip.addView(stripItem("Balas", v -> actionReply()));
        strip.addView(divider());
        strip.addView(stripItem("Scan", v -> actionScan()));
        root.addView(strip);

        // Panel hasil: hanya tampil saat ada hasil.
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(round(cPanel, 12));
        panel.setVisibility(View.GONE);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, -2);
        plp.setMargins(dp(4), dp(2), dp(4), dp(4));
        root.addView(panel, plp);

        ScrollView sv = new ScrollView(this);
        sv.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(88)));
        result = new TextView(this);
        result.setTextColor(cText);
        result.setTextSize(15);
        result.setPadding(dp(12), dp(10), dp(12), dp(6));
        sv.addView(result);
        panel.addView(sv);

        LinearLayout actions = row();
        actions.setGravity(Gravity.END);
        closeBtn = textAction("Tutup", cHint, v -> hidePanel());
        insertBtn = textAction("Sisipkan", cAccent, v -> insertPending());
        actions.addView(closeBtn);
        actions.addView(insertBtn);
        panel.addView(actions);

        keysBox = new LinearLayout(this);
        keysBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(keysBox);
        buildKeys();
        return root;
    }

    private TextView stripItem(String label, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(cText);
        t.setTextSize(16);
        t.setGravity(Gravity.CENTER);
        t.setLayoutParams(new LinearLayout.LayoutParams(0, -1, 1f));
        t.setOnClickListener(l);
        return t;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(cDivider);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(1), dp(20));
        v.setLayoutParams(lp);
        return v;
    }

    private TextView textAction(String label, int color, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(color);
        t.setTextSize(14);
        t.setPadding(dp(16), dp(8), dp(16), dp(10));
        t.setOnClickListener(l);
        return t;
    }

    private void hidePanel() {
        pending = "";
        panel.setVisibility(View.GONE);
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
        if (q.isEmpty()) { show("Ketik pertanyaan di kolom teks dulu, lalu tekan Tanya.", false); return; }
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
            show("Tidak ada teks yang bisa dibaca. Aktifkan 'Keyboard - Pembaca Layar' di Aksesibilitas, atau salin pesan lawan bicara dulu.", false);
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
            show("Aktifkan 'Keyboard - Pembaca Layar' di Pengaturan > Aksesibilitas dulu.", false);
            return;
        }
        final String text = s.readScreenText();
        final boolean vip = true;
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
        if (!Prefs.ready(this)) { show("Buka aplikasi Keyboard dulu untuk mengisi alamat server dan key.", false); return false; }
        if (busy) return false;
        return true;
    }

    private void show(String text, boolean canInsert) {
        if (result == null) return;
        result.setText(text);
        panel.setVisibility(View.VISIBLE);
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
        hidePanel();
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
        keysBox.addView(charRow(symbols ? S1 : L1, 0f));
        keysBox.addView(charRow(symbols ? S2 : L2, symbols ? 0f : 0.5f));
        LinearLayout r3 = row();
        r3.addView(special(symbols ? "=\\<" : "\u21E7", 1.5f, shift && !symbols, v -> {
            if (!symbols) { shift = !shift; buildKeys(); }
        }));
        for (String k : (symbols ? S3 : L3)) r3.addView(charKey(k));
        Button del = special("\u232B", 1.5f, false, null);
        del.setOnTouchListener(new RepeatDelete());
        r3.addView(del);
        keysBox.addView(r3);
        LinearLayout r4 = row();
        r4.addView(special(symbols ? "ABC" : "?123", 1.5f, false, v -> { symbols = !symbols; shift = false; buildKeys(); }));
        r4.addView(special("\uD83C\uDF10", 1f, false, v -> switchKeyboard()));
        r4.addView(charKeyText(",", 1f, true));
        Button space = keyButton("Indonesia", cKey, 4.5f);
        space.setTextSize(12);
        space.setTextColor(cHint);
        space.setOnClickListener(v -> commit(" "));
        r4.addView(space);
        r4.addView(charKeyText(".", 1f, true));
        Button enter = keyButton("\u21B5", cAccent, 1.5f);
        enter.setTextColor(cAccentText);
        enter.setOnClickListener(v -> enter());
        r4.addView(enter);
        keysBox.addView(r4);
    }

    private LinearLayout charRow(String[] keys, float pad) {
        LinearLayout r = row();
        if (pad > 0) r.addView(spacer(pad));
        for (String k : keys) r.addView(charKey(k));
        if (pad > 0) r.addView(spacer(pad));
        return r;
    }

    private View spacer(float weight) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(0, dp(1), weight));
        return v;
    }

    private Button charKey(String k) { return charKeyText(shift && !symbols ? k.toUpperCase() : k, 1f, false); }

    private Button charKeyText(String label, float weight, boolean small) {
        Button b = keyButton(label, small ? cSpecial : cKey, weight);
        b.setOnClickListener(v -> {
            commit(label);
            if (shift && !symbols) { shift = false; buildKeys(); }
        });
        return b;
    }

    private Button special(String label, float weight, boolean active, View.OnClickListener l) {
        Button b = keyButton(label, active ? cAccent : cSpecial, weight);
        b.setTextColor(active ? cAccentText : cText);
        b.setTextSize(label.length() > 2 ? 14 : 18);
        if (l != null) b.setOnClickListener(l);
        return b;
    }

    private Button keyButton(String label, int color, float weight) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(cText);
        b.setTextSize(20);
        b.setTypeface(Typeface.DEFAULT);
        b.setPadding(0, 0, 0, 0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setStateListAnimator(null);
        b.setBackground(keyBg(color));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(50), weight);
        lp.setMargins(dp(2), dp(3), dp(2), dp(3));
        b.setLayoutParams(lp);
        return b;
    }

    private android.graphics.drawable.StateListDrawable keyBg(int color) {
        android.graphics.drawable.StateListDrawable d = new android.graphics.drawable.StateListDrawable();
        d.addState(new int[]{android.R.attr.state_pressed}, round(shade(color), 7));
        d.addState(new int[]{}, round(color, 7));
        return d;
    }

    private int shade(int c) {
        float[] hsv = new float[3];
        Color.colorToHSV(c, hsv);
        hsv[2] = hsv[2] > 0.5f ? hsv[2] * 0.85f : Math.min(1f, hsv[2] * 1.4f + 0.08f);
        return Color.HSVToColor(hsv);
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
