package com.yasamdev.keyboardai;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ColorSpace;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.view.ContextThemeWrapper;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Yasam AI melayang untuk seluruh HP. Panel-nya adalah panel.html dari server yang sama dengan apk-ai
 * (tampilan dan fitur identik); layanan ini menyediakan jembatan YasamHost: membaca layar, memilih jawaban,
 * menekan tombol lanjut, dan memotret layar lewat Aksesibilitas.
 */
public class ScreenReaderService extends AccessibilityService {
    static volatile ScreenReaderService instance;

    private static final float FAB_ALPHA = 0.5f, FAB_HIDDEN_ALPHA = 0.2f;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private TextView fab;
    private WindowManager.LayoutParams fabLp, panelLp;
    private WebView panelWeb;
    private boolean panelOpen = false, panelLoaded = false, fabHidden = false;
    private int imeH = 0;
    private Runnable changeTask;

    interface ShotCallback { void done(String base64OrNull); }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    // ---------- Siklus hidup ----------

    @Override protected void onServiceConnected() {
        instance = this;
        ui.post(() -> { try { setup(); } catch (Throwable t) { toast("Yasam AI gagal tampil: " + t.getMessage()); } });
    }

    @Override public void onInterrupt() { }

    @Override public boolean onUnbind(android.content.Intent i) { teardown(); instance = null; return super.onUnbind(i); }
    @Override public void onDestroy() { teardown(); instance = null; super.onDestroy(); }

    private void teardown() {
        try { if (panelWeb != null) { wm.removeView(panelWeb); panelWeb.destroy(); } } catch (Exception ignored) { }
        try { if (fab != null) wm.removeView(fab); } catch (Exception ignored) { }
        panelWeb = null; fab = null; panelOpen = false;
    }

    /** Isi halaman berubah (soal berikutnya pada kuis satu halaman): beri tahu panel untuk auto scan. */
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        if (panelWeb == null || !panelLoaded || e == null) return;
        CharSequence pkg = e.getPackageName();
        String p = pkg == null ? "" : pkg.toString();
        if (p.equals(getPackageName()) || p.contains("inputmethod") || p.contains("systemui")) return;
        if (changeTask != null) ui.removeCallbacks(changeTask);
        changeTask = () -> sendToPanel("onContentChanged", "");
        ui.postDelayed(changeTask, 1200);
    }

    // ---------- Jendela melayang ----------

    private void setup() {
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        setupPanel();
        setupFab();
    }

    private GradientDrawable oval() {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColors(new int[]{Color.parseColor("#7C3AED"), Color.parseColor("#06B6D4")});
        g.setOrientation(GradientDrawable.Orientation.TL_BR);
        g.setStroke(dp(2), Color.parseColor("#80FFFFFF"));
        return g;
    }

    private void setupFab() {
        final int size = dp(56);
        fab = new TextView(this);
        fab.setText("Y");
        fab.setTextColor(Color.WHITE);
        fab.setTextSize(16);
        fab.setTypeface(null, Typeface.BOLD);
        fab.setGravity(Gravity.CENTER);
        fab.setBackground(oval());
        fab.setElevation(dp(8));
        fab.setAlpha(FAB_ALPHA);
        fabLp = new WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
        fabLp.gravity = Gravity.TOP | Gravity.START;
        android.content.SharedPreferences sp = getSharedPreferences("yasam_fab", MODE_PRIVATE);
        int sw = getResources().getDisplayMetrics().widthPixels, sh = getResources().getDisplayMetrics().heightPixels;
        fabLp.x = sp.getInt("x", sw - size - dp(8));
        fabLp.y = sp.getInt("y", Math.round(sh * 0.45f));
        final int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        fab.setOnTouchListener(new View.OnTouchListener() {
            float dx, dy; int sx, sy; boolean moved;
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        dx = e.getRawX(); dy = e.getRawY(); sx = fabLp.x; sy = fabLp.y; moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float mx = e.getRawX() - dx, my = e.getRawY() - dy;
                        if (Math.abs(mx) > slop || Math.abs(my) > slop) moved = true;
                        if (moved && !fabHidden) {
                            fabLp.x = Math.max(0, Math.min(getResources().getDisplayMetrics().widthPixels - size, sx + Math.round(mx)));
                            fabLp.y = Math.max(0, Math.min(getResources().getDisplayMetrics().heightPixels - size, sy + Math.round(my)));
                            try { wm.updateViewLayout(fab, fabLp); } catch (Exception ignored) { }
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                        if (moved) {
                            sp.edit().putInt("x", fabLp.x).putInt("y", fabLp.y).apply();
                        } else if (fabHidden) {
                            setFabHidden(false);
                        } else {
                            openPanel();
                        }
                        return true;
                }
                return false;
            }
        });
        fab.setOnLongClickListener(v -> { if (fabHidden) setFabHidden(false); return true; });
        wm.addView(fab, fabLp);
        android.animation.ObjectAnimator pulse = android.animation.ObjectAnimator.ofPropertyValuesHolder(fab,
                android.animation.PropertyValuesHolder.ofFloat("scaleX", 1f, 1.08f),
                android.animation.PropertyValuesHolder.ofFloat("scaleY", 1f, 1.08f));
        pulse.setDuration(1300);
        pulse.setStartDelay(2400);
        pulse.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        pulse.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        pulse.start();
    }

    private void setFabHidden(boolean hidden) {
        if (fab == null) return;
        fabHidden = hidden;
        int sw = getResources().getDisplayMetrics().widthPixels, size = dp(56);
        boolean left = fabLp.x + size / 2f < sw / 2f;
        if (hidden) {
            fab.animate().alpha(FAB_HIDDEN_ALPHA).scaleX(0.55f).scaleY(0.55f).setDuration(220).start();
            fabLp.x = left ? Math.round(-size * 0.32f) : Math.round(sw - size * 0.68f);
        } else {
            fab.animate().alpha(FAB_ALPHA).scaleX(1f).scaleY(1f).setDuration(220).start();
            fabLp.x = left ? dp(8) : sw - size - dp(8);
        }
        try { wm.updateViewLayout(fab, fabLp); } catch (Exception ignored) { }
    }

    private void setupPanel() {
        panelWeb = new WebView(new ContextThemeWrapper(this, android.R.style.Theme_DeviceDefault));
        panelWeb.setBackgroundColor(Color.TRANSPARENT);
        WebSettings ps = panelWeb.getSettings();
        ps.setJavaScriptEnabled(true);
        ps.setDomStorageEnabled(true);
        panelWeb.addJavascriptInterface(new PanelBridge(), "YasamHost");
        panelWeb.addJavascriptInterface(new OverlayBridge(), "YasamOv");
        panelWeb.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return !request.getUrl().toString().startsWith(Config.SERVER + "/");
            }
            @Override public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (url == null || !url.startsWith(Config.SERVER + "/")) return;
                panelLoaded = true;
                // Auto scan mati di pemakaian pertama (di semua aplikasi, bukan hanya halaman soal); bisa dinyalakan dari tombolnya.
                // Beri tahu aplikasi saat kolom ketik fokus supaya tinggi panel menyesuaikan keyboard.
                view.evaluateJavascript("(function(){try{if(!localStorage.getItem('ov_init')){localStorage.setItem('ov_init','1');"
                        + "var b=document.getElementById('btnAuto');if(b&&/ON/.test(b.textContent))b.click();}"
                        + "var t=document.getElementById('input');if(t&&!t.__ov){t.__ov=1;"
                        + "t.addEventListener('focus',function(){YasamOv.typing(true)});"
                        + "t.addEventListener('blur',function(){YasamOv.typing(false)});}}catch(e){}})()", null);
            }
            @Override public void onReceivedError(WebView view, WebResourceRequest request, android.webkit.WebResourceError error) {
                super.onReceivedError(view, request, error);
                if (request.isForMainFrame()) {
                    panelLoaded = false;
                    view.loadDataWithBaseURL(null,
                            "<html><body style='margin:0;background:#0F1226;color:#EAEAFF;font:15px sans-serif;display:flex;align-items:center;justify-content:center;height:100vh;text-align:center;padding:24px'>Yasam AI butuh internet.<br>Tutup lalu buka lagi setelah tersambung.</body></html>",
                            "text/html", "UTF-8", null);
                }
            }
        });
        if (Build.VERSION.SDK_INT >= 30) {
            panelWeb.setOnApplyWindowInsetsListener((v, ins) -> {
                int h = ins.getInsets(WindowInsets.Type.ime()).bottom;
                if (h != imeH) { imeH = h; applyPanelSize(); }
                return ins;
            });
        }
        // Tertutup: jendela 1x1 yang tidak bisa disentuh, tetapi JavaScript tetap hidup (untuk auto scan).
        panelLp = new WindowManager.LayoutParams(1, 1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                closedFlags(), PixelFormat.TRANSLUCENT);
        panelLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        panelLp.softInputMode = Build.VERSION.SDK_INT >= 30 ? WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
                : WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN;
        panelWeb.setAlpha(0f);
        wm.addView(panelWeb, panelLp);
        panelWeb.loadUrl(Config.PANEL_URL);
    }

    private int closedFlags() {
        return WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
    }

    private int openFlags() {
        return WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
    }

    private void applyPanelSize() {
        if (panelWeb == null || !panelOpen) return;
        int sw = getResources().getDisplayMetrics().widthPixels, sh = getResources().getDisplayMetrics().heightPixels;
        int avail = sh - imeH - dp(36) - dp(8);
        panelLp.width = sw - dp(16);
        panelLp.height = Math.max(dp(200), Math.min(dp(560), avail));
        panelLp.y = imeH + dp(8);
        panelLp.flags = openFlags();
        try { wm.updateViewLayout(panelWeb, panelLp); } catch (Exception ignored) { }
    }

    private void openPanel() {
        if (panelWeb == null) return;
        if (fabHidden) setFabHidden(false);
        if (!panelLoaded) panelWeb.loadUrl(Config.PANEL_URL);
        panelOpen = true;
        applyPanelSize();
        panelWeb.setAlpha(0f);
        panelWeb.setTranslationY(dp(36));
        panelWeb.animate().alpha(1f).translationY(0f).setDuration(240)
                .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        if (fab != null) fab.setVisibility(View.GONE);
        panelWeb.requestFocus();
        sendToPanel("onOpen", "");
    }

    private void closePanel() {
        if (panelWeb == null) return;
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(panelWeb.getWindowToken(), 0);
        panelOpen = false;
        imeH = 0;
        panelWeb.animate().cancel();
        panelWeb.setAlpha(0f);
        panelLp.width = 1; panelLp.height = 1; panelLp.y = 0; panelLp.flags = closedFlags();
        try { wm.updateViewLayout(panelWeb, panelLp); } catch (Exception ignored) { }
        if (fab != null) fab.setVisibility(View.VISIBLE);
        sendToPanel("onClose", "");
    }

    private void sendToPanel(String fn, String argJson) {
        if (panelWeb == null) return;
        panelWeb.evaluateJavascript("window.Yasam&&window.Yasam." + fn + "&&window.Yasam." + fn + "(" + argJson + ")", null);
    }

    private void toast(String m) { Toast.makeText(this, m, Toast.LENGTH_SHORT).show(); }

    // ---------- Jembatan ke panel.html ----------

    private final class PanelBridge {
        @JavascriptInterface public String tier() { return "vip"; }
        @JavascriptInterface public String key() { return Config.KEY; }
        @JavascriptInterface public void scanText() { ui.post(() -> pushPageText()); }
        @JavascriptInterface public void pick(final String q, final String text, final String key) { ui.post(() -> pickOnScreen(q, text, key)); }
        @JavascriptInterface public void next() { ui.post(() -> goNext()); }
        @JavascriptInterface public void copy(final String t) {
            ui.post(() -> {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("Teks", t == null ? "" : t));
                toast("Tersalin");
            });
        }
        @JavascriptInterface public void toast(final String m) { ui.post(() -> ScreenReaderService.this.toast(m)); }
        @JavascriptInterface public void close() { ui.post(() -> closePanel()); }
        @JavascriptInterface public void hide() { ui.post(() -> { closePanel(); setFabHidden(true); toast("Yasam AI jadi titik redup di tepi layar. Ketuk titik itu untuk menampilkan lagi."); }); }
        @JavascriptInterface public void captureScreen() { ui.post(() -> captureForPanel()); }
        @JavascriptInterface public void badge(final String t) { ui.post(() -> { if (fab != null) fab.setText(t == null || t.isEmpty() ? "Y" : t); }); }
    }

    private final class OverlayBridge {
        @JavascriptInterface public void typing(final boolean on) {
            ui.post(() -> { if (Build.VERSION.SDK_INT < 30 && panelOpen) { panelLp.height = on ? Math.round(getResources().getDisplayMetrics().heightPixels * 0.42f) : dp(560); applyPanelSizeLegacy(); } });
        }
    }

    private void applyPanelSizeLegacy() {
        try { wm.updateViewLayout(panelWeb, panelLp); } catch (Exception ignored) { }
    }

    // ---------- Membaca layar ----------

    private static final class Item {
        String text = "", cls = "";
        boolean checkable, checked, clickable, enabled;
        Rect r = new Rect();
        AccessibilityNodeInfo node;
    }

    private List<Item> snapshot() {
        List<Item> out = new ArrayList<>();
        try {
            List<AccessibilityWindowInfo> wins = getWindows();
            if (wins != null) {
                for (AccessibilityWindowInfo w : wins) {
                    if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                    AccessibilityNodeInfo root = w.getRoot();
                    if (root != null) walk(root, out, 0);
                }
            }
            if (out.isEmpty()) {
                AccessibilityNodeInfo root = getRootInActiveWindow();
                if (root != null) walk(root, out, 0);
            }
        } catch (Exception ignored) { }
        return out;
    }

    private void walk(AccessibilityNodeInfo n, List<Item> out, int depth) {
        if (n == null || out.size() > 3000 || depth > 60) return;
        if (!n.isVisibleToUser()) return;
        CharSequence pk = n.getPackageName();
        if (pk != null && getPackageName().contentEquals(pk)) return;
        CharSequence t = n.getText();
        if (t == null || t.length() == 0) t = n.getContentDescription();
        CharSequence cn = n.getClassName();
        String cls = cn == null ? "" : cn.toString();
        boolean ctl = n.isCheckable() || cls.contains("RadioButton") || cls.contains("CheckBox");
        if ((t != null && t.length() > 0) || ctl || cls.contains("Image")) {
            Item it = new Item();
            it.text = t == null ? "" : t.toString().replace('\u00a0', ' ').trim();
            it.cls = cls; it.checkable = ctl; it.checked = n.isChecked();
            it.clickable = n.isClickable(); it.enabled = n.isEnabled(); it.node = n;
            n.getBoundsInScreen(it.r);
            out.add(it);
        }
        for (int i = 0; i < n.getChildCount(); i++) walk(n.getChild(i), out, depth + 1);
    }

    private static final Pattern OPT_LINE = Pattern.compile("^\\(?[A-Ea-e][.)]\\s*\\S.*");
    private static final Pattern NEXT_EXACT = Pattern.compile("^(lanjut|lanjutkan|continue|>|>>|\u203a|\u00bb|\u2192)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern NEXT_LIKE = Pattern.compile("(next|selanjutnya|berikutnya)", Pattern.CASE_INSENSITIVE);

    private Item findNext(List<Item> items) {
        for (Item it : items) {
            String t = it.text;
            if (t.isEmpty() || t.length() > 30 || !it.enabled) continue;
            if (it.checkable || it.cls.contains("Image")) continue;
            if (NEXT_EXACT.matcher(t).matches() || NEXT_LIKE.matcher(t).find()) return it;
        }
        return null;
    }

    private void pushPageText() {
        String json = "null";
        try {
            List<Item> items = snapshot();
            StringBuilder sb = new StringBuilder();
            int ctl = 0, checked = 0, letters = 0;
            boolean bigImage = false;
            int sw = getResources().getDisplayMetrics().widthPixels, sh = getResources().getDisplayMetrics().heightPixels;
            String prev = "";
            for (Item it : items) {
                if (it.checkable) { ctl++; if (it.checked) checked++; }
                if (it.cls.contains("Image") && it.r.width() >= sw * 0.5 && it.r.height() >= sh * 0.12) bigImage = true;
                if (it.text.isEmpty() || it.text.equals(prev) || sb.length() >= 7000) continue;
                if (OPT_LINE.matcher(it.text).matches()) letters++;
                if (sb.length() > 0) sb.append('\n');
                sb.append(it.text);
                prev = it.text;
            }
            String text = sb.toString().trim();
            if (bigImage) text += "\n[GAMBAR: gambar besar di layar]";
            boolean quiz = ctl >= 2 || letters >= 2;
            JSONObject o = new JSONObject();
            o.put("quiz", quiz).put("text", text).put("vis", text).put("vq", false)
                    .put("nextReady", findNext(items) != null).put("checked", checked);
            json = o.toString();
        } catch (Exception ignored) { }
        sendToPanel("onPageText", json);
    }

    // ---------- Memilih jawaban & lanjut ----------

    private static String norm(String s) {
        return s == null ? "" : s.replace('\u00a0', ' ').replaceAll("\\s+", " ").trim().toLowerCase();
    }

    private static String stripKey(String s) {
        return norm(s).replaceFirst("^\\(?[a-h][.):]\\s+", "").trim();
    }

    private boolean clickItem(Item it) {
        AccessibilityNodeInfo n = it.node;
        for (int i = 0; i < 5 && n != null; i++) {
            if (n.isClickable() && n.isEnabled() && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
            n = n.getParent();
        }
        return tap(it.r.centerX(), it.r.centerY());
    }

    private boolean tap(int x, int y) {
        if (Build.VERSION.SDK_INT < 24 || x <= 0 || y <= 0) return false;
        Path p = new Path();
        p.moveTo(x, y);
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, 60)).build();
        return dispatchGesture(g, null, null);
    }

    private void pickOnScreen(String q, String optText, String key) {
        try {
            List<Item> items = snapshot();
            String question = String.valueOf(q);
            boolean img = question.startsWith("[GAMBAR]");
            if (img) question = question.replaceFirst("^\\[GAMBAR\\]\\s*", "");
            if (img && pickByLetter(items, key)) return;
            String want = stripKey(optText);
            if (want.isEmpty()) { toast("Opsi tidak ditemukan di layar."); return; }
            String qn = norm(question.replaceAll("\\\\\\(.*?\\\\\\)", " ")).replaceFirst("^\\d+[.)]\\s*", "");
            if (qn.length() > 25) qn = qn.substring(0, 25);
            int start = 0;
            if (qn.length() >= 6) {
                for (int i = 0; i < items.size(); i++) if (norm(items.get(i).text).contains(qn)) { start = i + 1; break; }
            }
            Item hit = bestOption(items, start, want);
            if (hit == null && start > 0) hit = bestOption(items, 0, want);
            if (hit == null) { toast("Opsi tidak ditemukan di layar."); return; }
            if (hit.checked) return;
            clickItem(hit);
        } catch (Exception e) { toast("Gagal memilih jawaban."); }
    }

    private Item bestOption(List<Item> items, int from, String want) {
        Item hit = null; int hitLen = Integer.MAX_VALUE;
        for (int i = from; i < items.size(); i++) {
            Item c = items.get(i);
            String t = stripKey(c.text);
            if (t.isEmpty()) continue;
            if (t.equals(want) || (want.length() > 3 && t.length() <= want.length() + 6 && t.contains(want))) {
                if (t.length() < hitLen) { hit = c; hitLen = t.length(); }
            }
        }
        return hit;
    }

    private boolean pickByLetter(List<Item> items, String key) {
        String k = key == null ? "" : key;
        if (!k.matches("^[A-Ha-h]$")) return false;
        String low = k.toLowerCase();
        Pattern re = Pattern.compile("^\\(?" + low + "[.):]?$");
        for (Item c : items) {
            if (c.text.length() > 0 && c.text.length() <= 6 && re.matcher(norm(c.text)).matches()) { clickItem(c); return true; }
        }
        List<Item> ctl = new ArrayList<>();
        for (Item c : items) if (c.checkable) ctl.add(c);
        int idx = "abcdefgh".indexOf(low);
        if (ctl.size() >= 2 && ctl.size() <= 8 && idx < ctl.size()) { clickItem(ctl.get(idx)); return true; }
        return false;
    }

    private void goNext() {
        Item n = findNext(snapshot());
        if (n == null) { toast("Tombol lanjut tidak ditemukan."); return; }
        clickItem(n);
    }

    // ---------- Potret layar ----------

    private void captureForPanel() {
        if (panelWeb == null) return;
        final boolean wasOpen = panelOpen;
        panelWeb.setAlpha(0f);
        if (fab != null) fab.setVisibility(View.GONE);
        ui.postDelayed(() -> takeShot(img -> {
            if (wasOpen) panelWeb.setAlpha(1f); else if (fab != null) fab.setVisibility(View.VISIBLE);
            if (img == null) sendToPanel("onImageError", JSONObject.quote("Layar tidak berhasil dipotret (butuh Android 11+)."));
            else sendToPanel("onImage", JSONObject.quote(img) + ",\"image/jpeg\",\"layar\"");
        }), 450);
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
                            float sc = Math.min(1f, 1280f / Math.max(soft.getWidth(), soft.getHeight()));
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
