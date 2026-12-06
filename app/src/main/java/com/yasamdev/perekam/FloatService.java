package com.yasamdev.perekam;

import android.accessibilityservice.AccessibilityService;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ColorSpace;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Tombol melayang (lewat Aksesibilitas, tanpa izin "tampil di atas aplikasi lain"): screenshot dan rekam layar. */
public class FloatService extends AccessibilityService {
    static volatile FloatService instance;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private WindowManager wm;
    private LinearLayout root, menu;
    private TextView main;
    private WindowManager.LayoutParams lp;
    private boolean menuOpen = false;
    private final Runnable tick = new Runnable() {
        @Override public void run() { refresh(); ui.postDelayed(this, 500); }
    };

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }

    @Override protected void onServiceConnected() {
        instance = this;
        ui.post(() -> { try { setup(); ui.post(tick); } catch (Throwable t) { toast("Gagal menampilkan tombol: " + t.getMessage()); } });
    }

    @Override public boolean onUnbind(Intent i) { teardown(); instance = null; return super.onUnbind(i); }
    @Override public void onDestroy() { teardown(); instance = null; super.onDestroy(); }

    private void teardown() {
        ui.removeCallbacks(tick);
        try { if (root != null) wm.removeView(root); } catch (Exception ignored) { }
        root = null;
    }

    private GradientDrawable circle(int color, boolean stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        if (stroke) g.setStroke(dp(1.5f), Color.parseColor("#66FFFFFF"));
        return g;
    }

    private TextView round(String label, int size, int bg, int textSp) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(textSp);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setBackground(circle(bg, true));
        t.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        return t;
    }

    private void setup() {
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);

        main = round("◎", dp(46), Color.parseColor("#CC202124"), 20);
        main.setAlpha(0.7f);

        menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.HORIZONTAL);
        menu.setVisibility(View.GONE);
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(Color.parseColor("#E6202124"));
        pill.setCornerRadius(dp(30));
        menu.setBackground(pill);
        menu.setPadding(dp(6), dp(4), dp(6), dp(4));
        TextView shot = round("📷", dp(42), Color.parseColor("#3C4043"), 18);
        TextView rec = round("⏺", dp(42), Color.parseColor("#C5221F"), 18);
        TextView close = round("✕", dp(42), Color.parseColor("#3C4043"), 16);
        for (TextView t : new TextView[]{shot, rec, close}) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(42), dp(42));
            p.setMargins(dp(3), 0, dp(3), 0);
            t.setLayoutParams(p);
            menu.addView(t);
        }
        shot.setOnClickListener(v -> { setMenu(false); screenshot(); });
        rec.setOnClickListener(v -> { setMenu(false); startRecord(); });
        close.setOnClickListener(v -> setMenu(false));

        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-2, -2);
        mlp.leftMargin = dp(6);
        root.addView(main);
        root.addView(menu, mlp);

        lp = new WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        android.content.SharedPreferences sp = getSharedPreferences("pos", MODE_PRIVATE);
        lp.x = sp.getInt("x", dp(8));
        lp.y = sp.getInt("y", Math.round(getResources().getDisplayMetrics().heightPixels * 0.4f));

        final int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        main.setOnTouchListener(new View.OnTouchListener() {
            float dx, dy; int sx, sy; boolean moved;
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        dx = e.getRawX(); dy = e.getRawY(); sx = lp.x; sy = lp.y; moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float mx = e.getRawX() - dx, my = e.getRawY() - dy;
                        if (Math.abs(mx) > slop || Math.abs(my) > slop) moved = true;
                        if (moved) {
                            lp.x = Math.max(0, sx + Math.round(mx));
                            lp.y = Math.max(0, sy + Math.round(my));
                            try { wm.updateViewLayout(root, lp); } catch (Exception ignored) { }
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                        if (moved) sp.edit().putInt("x", lp.x).putInt("y", lp.y).apply();
                        else onMainTap();
                        return true;
                }
                return false;
            }
        });
        wm.addView(root, lp);
    }

    private void onMainTap() {
        if (RecorderService.recording) {
            startService(new Intent(this, RecorderService.class).setAction("STOP"));
            return;
        }
        setMenu(!menuOpen);
    }

    private void setMenu(boolean open) {
        menuOpen = open;
        menu.setVisibility(open ? View.VISIBLE : View.GONE);
        main.setAlpha(open ? 1f : 0.7f);
        try { wm.updateViewLayout(root, lp); } catch (Exception ignored) { }
    }

    /** Memperbarui tampilan tombol utama: merah dengan waktu saat merekam. */
    private void refresh() {
        if (main == null) return;
        if (RecorderService.recording) {
            long s = (System.currentTimeMillis() - RecorderService.startMs) / 1000;
            main.setText(String.format(Locale.US, "■\n%d:%02d", s / 60, s % 60));
            main.setTextSize(10);
            main.setBackground(circle(Color.parseColor("#E5C5221F"), true));
            main.setAlpha(0.9f);
            if (menuOpen) setMenu(false);
        } else if ("◎".equals(main.getText().toString()) == false) {
            main.setText("◎");
            main.setTextSize(20);
            main.setBackground(circle(Color.parseColor("#CC202124"), true));
            main.setAlpha(menuOpen ? 1f : 0.7f);
        }
    }

    // ---------- Screenshot ----------

    private void screenshot() {
        // Sembunyikan tombol sebentar agar tidak ikut terpotret.
        root.setVisibility(View.INVISIBLE);
        ui.postDelayed(() -> {
            if (Build.VERSION.SDK_INT >= 30) {
                takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback() {
                    @Override public void onSuccess(ScreenshotResult r) {
                        root.setVisibility(View.VISIBLE);
                        try {
                            HardwareBuffer hb = r.getHardwareBuffer();
                            ColorSpace cs = r.getColorSpace();
                            Bitmap hw = Bitmap.wrapHardwareBuffer(hb, cs);
                            final Bitmap soft = hw == null ? null : hw.copy(Bitmap.Config.ARGB_8888, false);
                            hb.close();
                            if (soft == null) { toast("Screenshot gagal."); return; }
                            io.execute(() -> save(soft));
                        } catch (Throwable t) { toast("Screenshot gagal."); }
                    }
                    @Override public void onFailure(int code) {
                        root.setVisibility(View.VISIBLE);
                        toast(code == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT ? "Tunggu sebentar lalu coba lagi." : "Screenshot gagal.");
                    }
                });
            } else {
                // Android 9-10: pakai screenshot bawaan sistem (otomatis masuk Galeri).
                performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT);
                ui.postDelayed(() -> root.setVisibility(View.VISIBLE), 800);
            }
        }, 350);
    }

    private void save(Bitmap bmp) {
        try {
            String name = "Screenshot_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".png";
            ContentValues v = new ContentValues();
            v.put(MediaStore.Images.Media.DISPLAY_NAME, name);
            v.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
            v.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Perekam Layar");
            v.put(MediaStore.Images.Media.IS_PENDING, 1);
            android.net.Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
            if (uri == null) throw new Exception("insert gagal");
            try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, os);
            }
            ContentValues done = new ContentValues();
            done.put(MediaStore.Images.Media.IS_PENDING, 0);
            getContentResolver().update(uri, done, null, null);
            toast("Screenshot tersimpan di Galeri");
        } catch (Exception e) {
            toast("Gagal menyimpan screenshot.");
        }
    }

    // ---------- Rekam layar ----------

    private void startRecord() {
        Intent i = new Intent(this, RecordPermissionActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
    }

    private void toast(String m) { ui.post(() -> Toast.makeText(getApplicationContext(), m, Toast.LENGTH_SHORT).show()); }
}
