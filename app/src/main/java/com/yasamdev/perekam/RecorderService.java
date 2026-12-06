package com.yasamdev.perekam;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.util.DisplayMetrics;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Merekam layar (MediaProjection + MediaRecorder) dan menyimpan MP4 ke Galeri (Movies/Perekam Layar). */
public class RecorderService extends Service {
    static volatile boolean recording = false;
    static volatile long startMs = 0;

    private MediaProjection projection;
    private VirtualDisplay display;
    private MediaRecorder recorder;
    private ParcelFileDescriptor pfd;
    private Uri uri;
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent in, int flags, int startId) {
        if (in != null && "STOP".equals(in.getAction())) { stopRecording(); return START_NOT_STICKY; }
        if (recording || in == null) return START_NOT_STICKY;
        startForegroundNotice();
        try {
            start(in.getIntExtra("code", 0), (Intent) in.getParcelableExtra("data"));
        } catch (Throwable t) {
            toast("Gagal mulai merekam: " + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage()));
            cleanup(true);
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void startForegroundNotice() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("rekam", "Rekam layar", NotificationManager.IMPORTANCE_LOW));
        Notification n = new Notification.Builder(this, "rekam")
                .setSmallIcon(android.R.drawable.presence_video_online)
                .setContentTitle("Merekam layar")
                .setContentText("Ketuk tombol merah melayang untuk berhenti")
                .setOngoing(true).build();
        startForeground(77, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
    }

    private void start(int code, Intent data) throws Exception {
        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        projection = mpm.getMediaProjection(code, data);
        projection.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() { ui.post(() -> stopRecording()); }
        }, ui);

        DisplayMetrics dm = getResources().getDisplayMetrics();
        float sc = Math.min(1f, 1920f / Math.max(dm.widthPixels, dm.heightPixels));
        int w = (Math.round(dm.widthPixels * sc) / 2) * 2, h = (Math.round(dm.heightPixels * sc) / 2) * 2;

        String name = "Rekam_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".mp4";
        ContentValues v = new ContentValues();
        v.put(MediaStore.Video.Media.DISPLAY_NAME, name);
        v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        v.put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Perekam Layar");
        v.put(MediaStore.Video.Media.IS_PENDING, 1);
        uri = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new Exception("Tidak bisa membuat file di Galeri");
        pfd = getContentResolver().openFileDescriptor(uri, "w");

        boolean mic = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        recorder = new MediaRecorder();
        if (mic) recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
        recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
        recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
        recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
        if (mic) {
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioEncodingBitRate(128000);
            recorder.setAudioSamplingRate(44100);
        }
        recorder.setVideoSize(w, h);
        recorder.setVideoFrameRate(30);
        recorder.setVideoEncodingBitRate(8_000_000);
        recorder.setOutputFile(pfd.getFileDescriptor());
        recorder.prepare();
        display = projection.createVirtualDisplay("rekam", w, h, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, recorder.getSurface(), null, null);
        recorder.start();
        startMs = System.currentTimeMillis();
        recording = true;
    }

    private void stopRecording() {
        if (!recording) { stopSelf(); return; }
        boolean tooShort = System.currentTimeMillis() - startMs < 1000;
        recording = false;
        boolean ok = true;
        try { recorder.stop(); } catch (Throwable t) { ok = false; }
        cleanup(!ok || tooShort);
        toast(ok && !tooShort ? "Rekaman tersimpan di Galeri" : "Rekaman terlalu singkat, tidak disimpan");
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void cleanup(boolean deleteFile) {
        try { if (recorder != null) recorder.release(); } catch (Throwable ignored) { }
        try { if (display != null) display.release(); } catch (Throwable ignored) { }
        try { if (projection != null) projection.stop(); } catch (Throwable ignored) { }
        try { if (pfd != null) pfd.close(); } catch (Throwable ignored) { }
        if (uri != null) {
            try {
                if (deleteFile) getContentResolver().delete(uri, null, null);
                else {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.Video.Media.IS_PENDING, 0);
                    getContentResolver().update(uri, v, null, null);
                }
            } catch (Throwable ignored) { }
        }
        recorder = null; display = null; projection = null; pfd = null; uri = null; recording = false;
    }

    private void toast(String m) { ui.post(() -> Toast.makeText(getApplicationContext(), m, Toast.LENGTH_LONG).show()); }

    @Override public void onDestroy() { if (recording) { recording = false; cleanup(false); } super.onDestroy(); }
}
