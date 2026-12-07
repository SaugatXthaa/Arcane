package com.anime.app;

import android.os.Environment;
import android.os.StatFs;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * Real device storage stats for the Downloads screen.
 *
 * navigator.storage.estimate() inside the Android WebView reports an invented
 * quota (about 10 GB) instead of the phone's actual free space — that is why
 * the Downloads page showed a random "9.60 GB available". This plugin reads
 * the REAL numbers straight from the OS (StatFs on /data, where app-private
 * downloads live) so the UI shows true remaining capacity.
 */
@CapacitorPlugin(name = "DeviceStorage")
public class StoragePlugin extends Plugin {

    @PluginMethod
    public void getStats(PluginCall call) {
        try {
            StatFs data = new StatFs(Environment.getDataDirectory().getAbsolutePath());
            long total = data.getTotalBytes();
            long free = data.getAvailableBytes();

            JSObject ret = new JSObject();
            ret.put("totalBytes", total);
            ret.put("freeBytes", free);
            // what ARCANE itself stores (app-private files dir), when readable
            long appUsed = dirSize(getContext().getFilesDir()) + dirSize(getContext().getCacheDir());
            ret.put("appUsedBytes", appUsed);
            ret.put("source", "android-statfs");
            call.resolve(ret);
        } catch (Exception e) {
            call.reject("statfs failed: " + e.getMessage());
        }
    }

    private static long dirSize(java.io.File dir) {
        if (dir == null || !dir.exists()) return 0;
        long size = 0;
        java.io.File[] files = dir.listFiles();
        if (files == null) return 0;
        for (java.io.File f : files) {
            if (f.isDirectory()) size += dirSize(f);
            else size += f.length();
        }
        return size;
    }
}
