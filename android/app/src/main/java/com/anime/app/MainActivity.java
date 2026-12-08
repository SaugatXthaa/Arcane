package com.anime.app;

import android.os.Bundle;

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
    }
}
