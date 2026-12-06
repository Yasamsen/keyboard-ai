package com.yasamdev.perekam;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;
import android.widget.Toast;

/** Activity transparan: meminta izin mikrofon (opsional) lalu izin rekam layar, kemudian menyalakan RecorderService. */
public class RecordPermissionActivity extends Activity {
    private static final int REQ_MIC = 11, REQ_PROJ = 12;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
        } else {
            askProjection();
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        askProjection(); // mikrofon ditolak pun tetap merekam, hanya tanpa suara
    }

    private void askProjection() {
        MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ_PROJ);
    }

    @Override protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req == REQ_PROJ && result == RESULT_OK && data != null) {
            Intent i = new Intent(this, RecorderService.class);
            i.putExtra("code", result);
            i.putExtra("data", data);
            startForegroundService(i);
        } else {
            Toast.makeText(this, "Rekam layar dibatalkan.", Toast.LENGTH_SHORT).show();
        }
        finish();
    }
}
