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

import java.io.ByteArrayOutputStream;
import java.util.List;

/**
 * Pembaca layar. Tidak melakukan apa-apa di latar belakang: hanya dipanggil saat pengguna menekan
 * Balas / Scan di keyboard. Teks dikumpulkan dari jendela aplikasi, tangkapan layar butuh Android 11+.
 */
public class ScreenReaderService extends AccessibilityService {
    static volatile ScreenReaderService instance;
    private static final int MAX_CHARS = 7000;

    interface ShotCallback { void done(String base64OrNull); }

    @Override protected void onServiceConnected() { instance = this; }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }
    @Override public boolean onUnbind(android.content.Intent i) { instance = null; return super.onUnbind(i); }
    @Override public void onDestroy() { instance = null; super.onDestroy(); }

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
