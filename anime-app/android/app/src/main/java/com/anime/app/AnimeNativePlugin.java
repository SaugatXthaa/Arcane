package com.anime.app;

import android.app.DownloadManager;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * True background downloads via the Android system DownloadManager (the
 * "AnimeNative" bridge the web layer looks up).
 *
 * Why: the WebView's anchor-click path previously NAVIGATED to the download
 * URL (the reported 404 page takeover) and never produced a file. The system
 * DownloadManager downloads with the app fully closed (notification, resume,
 * parallel queueing across episodes) into the public Movies/ARCANE folder.
 */
@CapacitorPlugin(name = "AnimeNative")
public class AnimeNativePlugin extends Plugin {

    @PluginMethod
    public void download(PluginCall call) {
        String url = call.getString("url");
        String filename = call.getString("filename");
        String headersJson = call.getString("headersJson");
        if (url == null || url.isEmpty()) {
            call.reject("missing url");
            return;
        }
        try {
            DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
            req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            String safeName = filename != null ? filename : "arcane-download.mp4";
            // Downloads/Movies + ARCANE subfolder (public, user-visible)
            req.setDestinationInExternalPublicDir(Environment.DIRECTORY_MOVIES, "ARCANE/" + safeName);
            req.setTitle(safeName);
            req.setDescription("ARCANE download");
            req.setMimeType("video/mp4");
            req.setVisibleInDownloadsUi(true);
            req.allowScanningByMediaScanner();

            if (headersJson != null && !headersJson.isEmpty()) {
                try {
                    JSONObject h = new JSONObject(headersJson);
                    java.util.Iterator<String> keys = h.keys();
                    while (keys.hasNext()) {
                        String k = keys.next();
                        String v = h.optString(k, "");
                        if (!k.isEmpty() && !v.isEmpty()) req.addRequestHeader(k, v);
                    }
                } catch (JSONException ignored) {
                    // headers are best-effort; the download URL carries what matters
                }
            }

            DownloadManager dm = (DownloadManager) getContext().getSystemService(Context.DOWNLOAD_SERVICE);
            if (dm == null) {
                call.reject("download manager unavailable");
                return;
            }
            long id = dm.enqueue(req);

            JSObject ret = new JSObject();
            ret.put("downloadId", id);
            ret.put("queued", true);
            call.resolve(ret);
        } catch (Exception e) {
            call.reject("download enqueue failed: " + e.getMessage());
        }
    }
}
