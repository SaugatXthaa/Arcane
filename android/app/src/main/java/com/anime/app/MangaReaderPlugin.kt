package com.anime.app

import android.content.Intent
import com.getcapacitor.JSArray
import com.getcapacitor.JSObject
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.ActivityCallback
import com.getcapacitor.annotation.CapacitorPlugin

/**
 * MangaReaderPlugin — Capacitor bridge for the native page-curl manga reader.
 *
 * open({ pages, startIndex, isRTL, title, autoTurnIntervalSec, volumePageTurn })
 *   → parks the pages in MangaReaderSessionHolder (Binder-safe)
 *   → launches the fullscreen MangaCurlActivity
 *   → resolves { lastPageIndex, isRTL } when the reader closes
 */
@CapacitorPlugin(name = "MangaReader")
class MangaReaderPlugin : Plugin() {

    @PluginMethod
    fun open(call: PluginCall) {
        val pages: List<String> = try {
            val raw = call.getArray("pages")
            raw?.let { arr -> (0 until arr.length()).mapNotNull { idx -> arr.getString(idx) } } ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
        if (pages.isEmpty()) {
            call.reject("MangaReader requires a non-empty pages array")
            return
        }

        MangaReaderSessionHolder.pages = pages
        MangaReaderSessionHolder.startIndex = call.getInt("startIndex", 0) ?: 0
        MangaReaderSessionHolder.isRTL = call.getBoolean("isRTL", true) ?: true
        MangaReaderSessionHolder.title = call.getString("title", "") ?: ""
        MangaReaderSessionHolder.autoTurnIntervalSec = call.getInt("autoTurnIntervalSec", 0) ?: 0
        MangaReaderSessionHolder.volumePageTurn = call.getBoolean("volumePageTurn", true) ?: true
        MangaReaderSessionHolder.tapZones = call.getBoolean("tapZones", true) ?: true

        val intent = Intent(context, MangaCurlActivity::class.java)
        startActivityForResult(call, intent, "openResult")
    }

    @ActivityCallback
    fun openResult(call: PluginCall?, result: androidx.activity.result.ActivityResult) {
        if (call == null) return
        val data = result.data
        val out = JSObject()
        out.put("lastPageIndex", data?.getIntExtra("lastPageIndex", 0) ?: 0)
        out.put("isRTL", data?.getBooleanExtra("isRTL", true) ?: true)
        call.resolve(out)
    }
}
