package com.anime.app;

import android.app.PictureInPictureParams;
import android.os.Bundle;
import android.os.Build;
import android.util.Rational;

import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // real device storage stats for the Downloads screen (StatFs-based)
        registerPlugin(StoragePlugin.class);
        // DoH-resolving native HTTP bridge for the anti-DNS-failure path
        registerPlugin(SecureHttpPlugin.class);
        // system DownloadManager background downloads (AnimeNative.download)
        registerPlugin(AnimeNativePlugin.class);
        // native page-curl manga reader (Tachimanga parity)
        registerPlugin(MangaReaderPlugin.class);
        // player screen modes: real orientation lock + system Picture-in-Picture
        registerPlugin(ScreenModePlugin.class);
    }

    /**
     * Auto Picture-in-Picture (YouTube parity): pressing home / recents while
     * a video plays shrinks ARCANE into the floating PIP window instead of
     * stopping playback. Only when the player enabled Auto-PIP (setAutoPip).
     */
    @Override
    public void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (ScreenModePlugin.pipOnLeave && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                PictureInPictureParams.Builder b = new PictureInPictureParams.Builder().setAspectRatio(new Rational(16, 9));
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    b.setSeamlessResizeEnabled(false);
                }
                enterPictureInPictureMode(b.build());
            } catch (Exception ignored) {
            }
        }
    }
}
