package com.anime.app;

import android.app.DownloadManager;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import android.content.Intent;
import android.speech.RecognizerIntent;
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

    /**
     * True video fullscreen for the CSS-fullscreen player: hides the status
     * bar + navigation bar (immersive-sticky, so swipe-in is transient) and
     * rotates to landscape while the player is fullscreen. Called by the
     * shared fullscreen engine when a player enters/exits fullscreen mode.
     */
    @PluginMethod
    public void setImmersive(PluginCall call) {
        boolean enabled = call.getBoolean("enabled", true);
        getActivity().runOnUiThread(() -> {
            try {
                android.view.View decor = getActivity().getWindow().getDecorView();
                if (enabled) {
                    decor.setSystemUiVisibility(
                        android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | android.view.View.SYSTEM_UI_FLAG_FULLSCREEN
                            | android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
                    getActivity().setRequestedOrientation(
                        android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
                } else {
                    decor.setSystemUiVisibility(android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
                    getActivity().setRequestedOrientation(
                        android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
                }
                call.resolve();
            } catch (Exception e) {
                call.reject("immersive failed: " + e.getMessage());
            }
        });
    }

    /* ---- VOICE SEARCH (AnimeNative.startVoiceSearch) ----
     * The WebView ships no SpeechRecognition; voice search in the shells
     * runs through the system RecognizerIntent (Google speech engine) and
     * resolves { transcript } — the same contract as iOS SFSpeechRecognizer. */
    @PluginMethod
    public void startVoiceSearch(final PluginCall call) {
        android.app.Activity activity = getActivity();
        if (activity == null) {
            call.reject("activity unavailable");
            return;
        }
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, java.util.Locale.getDefault());
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT, "Search ARCANE");
        startActivityForResult(call, intent, "voiceResult");
    }

    @com.getcapacitor.annotation.ActivityCallback
    private void voiceResult(PluginCall call, android.content.Intent data) {
        if (call == null) return;
        java.util.ArrayList<String> results = data != null
            ? data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            : null;
        com.getcapacitor.JSObject ret = new com.getcapacitor.JSObject();
        if (results != null && !results.isEmpty() && results.get(0) != null && !results.get(0).trim().isEmpty()) {
            ret.put("transcript", results.get(0).trim());
            call.resolve(ret);
        } else {
            call.reject("no speech recognized");
        }
    }
}
