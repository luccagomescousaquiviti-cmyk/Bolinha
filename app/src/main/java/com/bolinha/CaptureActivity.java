package com.bolinha;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;

/** Tela invisível: só mostra o pedido do Android para ver a tela, uma vez por pedido. */
public class CaptureActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (b != null) return;
        MediaProjectionManager m = getSystemService(MediaProjectionManager.class);
        Intent ask = Build.VERSION.SDK_INT >= 34
                ? m.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
                : m.createScreenCaptureIntent();
        startActivityForResult(ask, 1);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        startService(new Intent(this, OverlayService.class)
                .setAction("capture")
                .putExtra("question", getIntent().getStringExtra("question"))
                .putExtra("result", result)
                .putExtra("data", data));
        finish();
    }
}
