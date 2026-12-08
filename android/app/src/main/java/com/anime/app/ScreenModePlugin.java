package com.anime.app;

import android.app.PictureInPictureParams;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.util.Rational;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * Native screen modes for the player (YouTube parity):
 *  - landscape/portrait/unlock: real orientation LOCK (the WebView CSS
 *    fullscreen alone never rotated the device — the reported "fullscreen
 *    stays portrait" bug)
 *  - enterPip + setAutoPip: true system Picture-in-Picture. The whole
 *    activity minimizes into the floating window while the WebView keeps
 *    rendering the video; MainActivity auto-enters PIP on home-press while
 *    a video is playing when the user enables Auto-PIP.
 */
@CapacitorPlugin(name = "ScreenMode")
public class ScreenModePlugin extends Plugin {

    /** set from JS (player settings: Auto PIP) — read by MainActivity.onUserLeaveHint */
    public static volatile boolean pipOnLeave = false;

    private void setOrientation(final int value, final PluginCall call) {
        getActivity().runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    getActivity().setRequestedOrientation(value);
                } catch (Exception ignored) {
                }
                call.resolve();
            }
        });
    }

    @PluginMethod
    public void landscape(PluginCall call) {
        setOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, call);
    }

    @PluginMethod
    public void portrait(PluginCall call) {
        setOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT, call);
    }

    @PluginMethod
    public void unlock(PluginCall call) {
        // FULL_USER is API 26+; older devices fall back to unspecified
        int value = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? ActivityInfo.SCREEN_ORIENTATION_FULL_USER
                : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
        setOrientation(value, call);
    }

    @PluginMethod
    public void pipSupported(PluginCall call) {
        boolean ok = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && getActivity().getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE);
        JSObject out = new JSObject();
        out.put("supported", ok);
        call.resolve(out);
    }

    @PluginMethod
    public void enterPip(final PluginCall call) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            call.reject("pip-unsupported");
            return;
        }
        getActivity().runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    PictureInPictureParams.Builder b = new PictureInPictureParams.Builder().setAspectRatio(new Rational(16, 9));
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        b.setSeamlessResizeEnabled(false);
                    }
                    getActivity().enterPictureInPictureMode(b.build());
                    call.resolve();
                } catch (Exception e) {
                    call.reject("pip-failed", e);
                }
            }
        });
    }

    @PluginMethod
    public void setAutoPip(PluginCall call) {
        Boolean on = call.getBoolean("on");
        pipOnLeave = Boolean.TRUE.equals(on);
        call.resolve();
    }
}
