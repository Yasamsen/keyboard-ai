package com.yasamdev.keyboardai;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Bitmap;
import android.graphics.ColorSpace;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.util.Base64;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Panel melayang + pembaca layar. Layar hanya dibaca saat pengguna menekan Scan / Balas. Teks dikumpulkan dari jendela aplikasi, tangkapan layar butuh Android 11+.
 */
public class ScreenReaderService extends AccessibilityService {
    static volatile ScreenReaderService instance;
    private static final int MAX_CHARS = 7000;

    interface ShotCallback { void done(String base64OrNull); }

    @Override protected void onServiceConnected() {
        instance = this;
        try { showBubble(); } catch (Exception ignored) { }
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }
    @Override public boolean onUnbind(android.content.Intent i) { removeAll(); instance = null; return super.onUnbind(i); }
    @Override public void onDestroy() { removeAll(); instance = null; super.onDestroy(); }

    // ---------- Panel melayang ----------

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private WindowManager wm;
    private TextView bubble;
    private WindowManager.LayoutParams bubbleLp, panelLp;
    private LinearLayout panel;
    private EditText input;
    private TextView result;
    private boolean panelOpen = false, busy = false;
    private String lastAnswer = "";

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private GradientDrawable round(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private void removeAll() {
        try { if (panel != null && panelOpen) wm.removeView(panel); } catch (Exception ignored) { }
        try { if (bubble != null) wm.removeView(bubble); } catch (Exception ignored) { }
        panelOpen = false; bubble = null; panel = null;
    }

    private void showBubble() {
        if (bubble != null) return;
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        final int size = dp(44);
        bubble = new TextView(this);
        bubble.setText("\u2726");
        bubble.setTextColor(Color.WHITE);
        bubble.setTextSize(18);
        bubble.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(Color.parseColor("#3C4043"));
        bubble.setBackground(bg);
        bubble.setAlpha(0.55f);
        bubbleLp = new WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        bubbleLp.gravity = Gravity.TOP | Gravity.START;
        bubbleLp.x = 0;
        bubbleLp.y = dp(220);
        final int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        bubble.setOnTouchListener(new View.OnTouchListener() {
            float dx, dy; int sx, sy; boolean moved;
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        dx = e.getRawX(); dy = e.getRawY(); sx = bubbleLp.x; sy = bubbleLp.y; moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float mx = e.getRawX() - dx, my = e.getRawY() - dy;
                        if (Math.abs(mx) > slop || Math.abs(my) > slop) moved = true;
                        if (moved) { bubbleLp.x = sx + Math.round(mx); bubbleLp.y = sy + Math.round(my); try { wm.updateViewLayout(bubble, bubbleLp); } catch (Exception ignored) { } }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moved) togglePanel();
                        return true;
                }
                return false;
            }
        });
        wm.addView(bubble, bubbleLp);
    }

    private void togglePanel() { if (panelOpen) closePanel(); else openPanel(); }

    private void closePanel() {
        if (!panelOpen) return;
        try { wm.removeView(panel); } catch (Exception ignored) { }
        panelOpen = false;
        if (bubble != null) bubble.setAlpha(0.55f);
    }

    private void openPanel() {
        if (panel == null) buildPanel();
        int w = Math.min(getResources().getDisplayMetrics().widthPixels - dp(24), dp(420));
        panelLp = new WindowManager.LayoutParams(w, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        panelLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        panelLp.y = dp(60);
        panelLp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN;
        wm.addView(panel, panelLp);
        panelOpen = true;
        if (bubble != null) bubble.setAlpha(0.9f);
    }

    private void buildPanel() {
        int cBg = Color.parseColor("#202124"), cText = Color.parseColor("#E8EAED"), cHint = Color.parseColor("#9AA0A6");
        int cField = Color.parseColor("#2D2F31"), cAccent = Color.parseColor("#8AB4F8");
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(round(cBg, 18));
        panel.setPadding(dp(12), dp(10), dp(12), dp(10));
        panel.setElevation(dp(8));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("Asisten");
        title.setTextColor(cText);
        title.setTextSize(15);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        TextView x = new TextView(this);
        x.setText("\u2715");
        x.setTextColor(cHint);
        x.setTextSize(16);
        x.setPadding(dp(12), dp(4), dp(4), dp(4));
        x.setOnClickListener(v -> closePanel());
        head.addView(title);
        head.addView(x);
        panel.addView(head);

        input = new EditText(this);
        input.setHint("Tulis pertanyaan");
        input.setHintTextColor(cHint);
        input.setTextColor(cText);
        input.setTextSize(15);
        input.setMaxLines(3);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setBackground(round(cField, 12));
        input.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-1, -2);
        ilp.topMargin = dp(8);
        panel.addView(input, ilp);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.addView(actionBtn("Tanya", cAccent, true, v -> doAsk()));
        btns.addView(actionBtn("Scan layar", cField, false, v -> doScan()));
        btns.addView(actionBtn("Balas", cField, false, v -> doReply()));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.topMargin = dp(8);
        panel.addView(btns, blp);

        ScrollView sv = new ScrollView(this);
        sv.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(130)));
        result = new TextView(this);
        result.setTextColor(cText);
        result.setTextSize(14);
        result.setPadding(dp(4), dp(10), dp(4), dp(4));
        result.setText(Prefs.ready(this) ? "Tulis pertanyaan lalu tekan Tanya, atau tekan Scan layar / Balas untuk membaca layar."
                : "Buka aplikasi Asisten dulu untuk mengisi alamat server dan key.");
        sv.addView(result);
        panel.addView(sv);

        TextView copy = new TextView(this);
        copy.setText("Salin jawaban");
        copy.setTextColor(cAccent);
        copy.setTextSize(14);
        copy.setGravity(Gravity.END);
        copy.setPadding(dp(8), dp(6), dp(4), dp(2));
        copy.setOnClickListener(v -> {
            if (lastAnswer.isEmpty()) return;
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("jawaban", lastAnswer));
            copy.setText("Tersalin");
            ui.postDelayed(() -> copy.setText("Salin jawaban"), 1200);
        });
        panel.addView(copy);
    }

    private TextView actionBtn(String label, int color, boolean primary, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setGravity(Gravity.CENTER);
        t.setTextSize(14);
        t.setTextColor(primary ? Color.parseColor("#202124") : Color.parseColor("#E8EAED"));
        t.setBackground(round(color, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        lp.setMargins(dp(3), 0, dp(3), 0);
        t.setLayoutParams(lp);
        t.setOnClickListener(l);
        return t;
    }

    private interface Job { String call() throws Exception; }

    private void run(String loading, Job job) {
        if (busy) return;
        busy = true;
        result.setText(loading);
        io.execute(() -> {
            String out;
            try { out = job.call(); if (out == null || out.trim().isEmpty()) out = "AI tidak mengirim jawaban."; }
            catch (Exception e) { out = e.getMessage() == null ? "Terjadi kesalahan." : e.getMessage(); }
            final String fOut = out;
            ui.post(() -> { busy = false; lastAnswer = fOut; if (result != null) result.setText(fOut); });
        });
    }

    private boolean ready() {
        if (!Prefs.ready(this)) { result.setText("Buka aplikasi Asisten dulu untuk mengisi alamat server dan key."); return false; }
        return !busy;
    }

    private void doAsk() {
        if (!ready()) return;
        final String q = input.getText().toString().trim();
        if (q.isEmpty()) { result.setText("Tulis pertanyaan dulu."); return; }
        run("Menunggu jawaban...", () -> Api.chat(Prefs.server(this), Prefs.key(this), q));
    }

    private void doReply() {
        if (!ready()) return;
        String screen = readScreenText();
        if (screen.length() < 3) { result.setText("Tidak ada teks yang bisa dibaca di layar."); return; }
        if (screen.length() > 1500) screen = screen.substring(screen.length() - 1500);
        final String hint = input.getText().toString().trim();
        final String prompt = "Di bawah ini teks dari layar sebuah percakapan. Buat SATU balasan chat yang singkat, natural, dan sopan "
                + "untuk pesan terakhir lawan bicara, dalam bahasa yang sama dengan percakapan. Tulis hanya isi balasannya, tanpa tanda kutip atau penjelasan."
                + (hint.isEmpty() ? "" : " Maksud balasan saya: " + hint + ".")
                + "\n\n<<<LAYAR\n" + screen + "\nLAYAR>>>";
        run("Menyusun balasan...", () -> Api.chat(Prefs.server(this), Prefs.key(this), prompt));
    }

    private void doScan() {
        if (!ready()) return;
        final String text = readScreenText();
        if (text.length() >= 60) {
            run("Memindai soal...", () -> Api.solve(Prefs.server(this), Prefs.key(this), text, null));
            return;
        }
        // Teks sedikit: kemungkinan soal berupa gambar. Sembunyikan panel dan bubble sebentar agar tidak ikut terpotret.
        busy = true;
        result.setText("Memotret layar...");
        panel.setVisibility(View.INVISIBLE);
        bubble.setVisibility(View.INVISIBLE);
        ui.postDelayed(() -> takeShot(img -> {
            panel.setVisibility(View.VISIBLE);
            bubble.setVisibility(View.VISIBLE);
            busy = false;
            if (img == null) { result.setText("Gagal memotret layar (butuh Android 11+)."); return; }
            run("Membaca soal dari gambar...", () -> Api.solve(Prefs.server(this), Prefs.key(this), text, img));
        }), 450);
    }

    /** Teks yang terlihat di jendela aplikasi (bukan keyboard). */
    String readScreenText() {
        StringBuilder sb = new StringBuilder();
        try {
            List<AccessibilityWindowInfo> wins = getWindows();
            if (wins != null) {
                for (AccessibilityWindowInfo w : wins) {
                    if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                    AccessibilityNodeInfo root = w.getRoot();
                    if (root != null) collect(root, sb, 0);
                }
            }
            if (sb.length() == 0) {
                AccessibilityNodeInfo root = getRootInActiveWindow();
                if (root != null) collect(root, sb, 0);
            }
        } catch (Exception ignored) { }
        return sb.toString().trim();
    }

    private void collect(AccessibilityNodeInfo n, StringBuilder sb, int depth) {
        if (n == null || sb.length() >= MAX_CHARS || depth > 60) return;
        if (!n.isVisibleToUser()) return;
        if (getPackageName().contentEquals(n.getPackageName() == null ? "" : n.getPackageName())) return;
        CharSequence t = n.getText();
        if (t == null || t.length() == 0) t = n.getContentDescription();
        if (t != null && t.length() > 0) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(t);
        }
        for (int i = 0; i < n.getChildCount(); i++) collect(n.getChild(i), sb, depth + 1);
    }

    /** Tangkapan layar (Android 11+), dikecilkan lalu di-base64 sebagai JPEG. Null bila gagal. */
    void takeShot(final ShotCallback cb) {
        if (Build.VERSION.SDK_INT < 30) { cb.done(null); return; }
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback() {
                @Override public void onSuccess(ScreenshotResult r) {
                    String out = null;
                    try {
                        HardwareBuffer hb = r.getHardwareBuffer();
                        ColorSpace cs = r.getColorSpace();
                        Bitmap hw = Bitmap.wrapHardwareBuffer(hb, cs);
                        if (hw != null) {
                            Bitmap soft = hw.copy(Bitmap.Config.ARGB_8888, false);
                            int max = 1280;
                            float sc = Math.min(1f, max / (float) Math.max(soft.getWidth(), soft.getHeight()));
                            Bitmap small = sc < 1f
                                    ? Bitmap.createScaledBitmap(soft, Math.round(soft.getWidth() * sc), Math.round(soft.getHeight() * sc), true)
                                    : soft;
                            ByteArrayOutputStream bos = new ByteArrayOutputStream();
                            small.compress(Bitmap.CompressFormat.JPEG, 80, bos);
                            out = Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP);
                        }
                        hb.close();
                    } catch (Throwable ignored) { }
                    cb.done(out);
                }
                @Override public void onFailure(int code) { cb.done(null); }
            });
        } catch (Throwable t) {
            cb.done(null);
        }
    }
}
