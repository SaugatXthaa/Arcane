package com.arcane.downloads

import com.arcane.core.store.DownloadItem
import com.arcane.core.store.DataStore
import com.arcane.core.store.isMeteredNetwork
<<<<<<< HEAD
=======
import okio.Path.Companion.toPath
>>>>>>> main
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Download manager — the on-device queue around the ARCANE engine v2
 * (see [DownloadEngine] for the transport: meetube parallel chunks +
 * scancore queue disciplines). States: queued | downloading | paused |
 * done | failed. Partial bytes survive pause/crash via the sidecar ledger
 * and per-segment resume, so "Retry" and "Resume" never restart from zero.
 */
object DownloadManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private const val FILE = "arcane_downloads.json"

    private val _items = MutableStateFlow<List<DownloadItem>>(emptyList())
    val items: StateFlow<List<DownloadItem>> = _items.asStateFlow()

    internal val engine = DownloadEngine(
        scope = scope,
        onProgress = { id, done, total -> onEngineProgress(id, done, total) },
        onComplete = { id, paths, kind -> onEngineComplete(id, paths, kind) },
        onFail = { id, msg -> onEngineFail(id, msg) },
<<<<<<< HEAD
=======
        onSegments = { id, done, total -> onEngineSegments(id, done, total) },
>>>>>>> main
    )

    init {
        load()
        // scancore: interrupted downloads auto-resume shortly after launch
        scope.launch {
            delay(DL.RESUME_AFTER_LAUNCH_MS)
            val stale = _items.value.filter { it.state == "downloading" || it.state == "paused" }
            if (stale.isNotEmpty()) {
                _items.value = _items.value.map {
                    if (it.state == "downloading" || it.state == "paused") {
                        it.copy(state = "queued", errorMsg = "")
                    } else it
                }
                persist()
                pump()
            }
        }
    }

    private fun load() {
        val el = DataStore.readJsonElement(FILE) ?: return
        runCatching {
            val list = DataStore.json.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(DownloadItem.serializer()),
                el.toString(),
            )
            // anything that was mid-flight when the process died is queued again
            _items.value = list.map {
                if (it.state == "downloading") it.copy(state = "queued") else it
            }
        }
    }

    private fun persist() {
        val ser = kotlinx.serialization.builtins.ListSerializer(DownloadItem.serializer())
        DataStore.writeTextSync(FILE, DataStore.json.encodeToString(ser, _items.value))
    }

    /* ---------------- public API ---------------- */

    fun queue(item: DownloadItem) {
        val dup = _items.value.any {
            it.anilistId == item.anilistId && it.episode == item.episode &&
                it.audio == item.audio && it.state != "failed"
        }
        if (dup) return
        val withDefaults = item.copy(
            state = "queued",
            progressPct = 0f,
            bytesDownloaded = 0,
            bytesTotal = 0,
            errorMsg = "",
            createdAt = if (item.createdAt == 0L) com.arcane.core.store.nowMs() else item.createdAt,
        )
        _items.value = listOf(withDefaults) + _items.value
        persist()
        pump()
<<<<<<< HEAD
=======
        platformDownloadsKick()
>>>>>>> main
    }

    fun update(item: DownloadItem) {
        _items.value = _items.value.map { if (it.id == item.id) item else it }
        persist()
    }

    fun remove(item: DownloadItem) {
        engine.pause(item.id)
        _items.value = _items.value.filterNot { it.id == item.id }
        persist()
        scope.launch {
            Files.removeItem(item.id)
            // legacy Media3-engine artifacts from versions before v3.22
            runCatching { platformDownloadsRemove(item) }
        }
    }

    fun removeGroup(title: String) {
        val group = _items.value.filter { it.title == title }
        group.forEach { engine.pause(it.id) }
        _items.value = _items.value.filterNot { it.title == title }
        persist()
        scope.launch { group.forEach { Files.removeItem(it.id) } }
    }

    fun clearFailed() {
        val failed = _items.value.filter { it.state == "failed" }
        _items.value = _items.value.filterNot { it.state == "failed" }
        persist()
        scope.launch { failed.forEach { Files.removeItem(it.id); runCatching { platformDownloadsRemove(it) } } }
    }

    fun retry(item: DownloadItem) {
        // sidecar/per-segment resume keeps the bytes already downloaded
        _items.value = _items.value.map {
            if (it.id == item.id) {
                it.copy(state = "queued", errorMsg = "", progressPct = 0f)
            } else it
        }
        persist()
        pump()
    }

    fun pause(item: DownloadItem) {
        engine.pause(item.id)
        _items.value = _items.value.map {
            if (it.id == item.id && it.state == "downloading") it.copy(state = "paused") else it
        }
        persist()
    }

    fun resume(item: DownloadItem) = retry(item)

    /** scancore "Download next" — raise this queued item above its peers. */
    fun downloadNext(item: DownloadItem) {
        val rest = _items.value.filterNot { it.id == item.id }
        val queued = rest.filter { it.state == "queued" }
        val others = rest.filterNot { it.state == "queued" }
        _items.value = others + listOf(item.copy(priority = (queued.maxOfOrNull { it.priority } ?: 0) + 1)) + queued
        persist()
        pump()
    }

    fun byId(id: String): DownloadItem? = _items.value.firstOrNull { it.id == id }

    fun isWifiHolding(item: DownloadItem): Boolean =
        item.state == "queued" &&
            com.arcane.core.store.Settings.current.downloadOverWifiOnly &&
            isMeteredNetwork()

    /* ---------------- engine pump ---------------- */

    private fun pump() {
        val wifiOnly = com.arcane.core.store.Settings.current.downloadOverWifiOnly
        val metered = runCatching { isMeteredNetwork() }.getOrDefault(false)
        val queued = _items.value.filter { it.state == "queued" }
        queued.forEach { item ->
            if (wifiOnly && metered) return@forEach   // hold — waiting for Wi-Fi
            engine.start(item)
        }
    }

    /* ---------------- engine callbacks ---------------- */

    private fun onEngineProgress(id: String, done: Long, total: Long) {
        _items.value = _items.value.map { it ->
            if (it.id != id) return@map it
<<<<<<< HEAD
            val pct = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else it.progressPct
            // speed only makes sense for byte-based (progressive) downloads;
            // HLS progress is segment-count based
            val kind = it.kind.ifEmpty { if (it.type == "hls") "hls" else "file" }
            val deltaBytes = if (kind == "file") (done - it.bytesDownloaded).coerceAtLeast(0) else 0
            val dt = com.arcane.core.store.nowMs() - it.progressAt
            val speed = if (kind == "file" && dt > 300) (deltaBytes * 1000 / dt) else it.speedBps
            val eta = if (kind == "file" && speed > 0 && total > done) (total - done) / speed else -1L
            it.copy(
                state = "downloading",
                progressPct = pct,
                bytesDownloaded = if (kind == "file") done else it.bytesDownloaded,
                bytesTotal = if (kind == "file") total else it.bytesTotal,
                speedBps = speed,
                etaSec = eta,
                progressAt = com.arcane.core.store.nowMs(),
                kind = kind,
                segmentsDone = if (kind == "hls") done.toInt() else it.segmentsDone,
                segmentsTotal = if (kind == "hls") total.toInt() else it.segmentsTotal,
=======
            // byte-accurate transport on BOTH kinds: the engine now counts real
            // segment bytes for HLS, so speed/size rows match meetube's
            // "45% · 120 MB of 260 MB · 2.4 MB/s" exactly
            val deltaBytes = (done - it.bytesDownloaded).coerceAtLeast(0)
            val dt = com.arcane.core.store.nowMs() - it.progressAt
            val speed = if (dt > 300) deltaBytes * 1000 / dt else it.speedBps
            val eta = if (total > 0 && speed > 0 && total > done) (total - done) / speed else -1L
            it.copy(
                state = "downloading",
                bytesDownloaded = done.coerceAtLeast(0),
                bytesTotal = if (total >= 0) total else it.bytesTotal,
                speedBps = speed,
                etaSec = eta,
                progressAt = com.arcane.core.store.nowMs(),
>>>>>>> main
            )
        }
        // throttled persistence (500 ms cadence like the meetube registry)
        val now = com.arcane.core.store.nowMs()
        if (now - lastPersist >= 500) {
            lastPersist = now
            persist()
        }
    }

<<<<<<< HEAD
=======
    private fun onEngineSegments(id: String, done: Int, total: Int) {
        if (total <= 0) return
        _items.value = _items.value.map { it ->
            if (it.id != id) return@map it
            it.copy(
                segmentsDone = done,
                segmentsTotal = total,
                progressPct = if (it.progressPct <= 0.01f) (done * 100f / total) else it.progressPct,
            )
        }
    }

>>>>>>> main
    private var lastPersist = 0L

    private fun onEngineComplete(id: String, paths: List<String>, kind: String) {
        _items.value = _items.value.map {
            if (it.id == id) {
<<<<<<< HEAD
                it.copy(
                    state = "done",
                    progressPct = 1f,
=======
                // fill in the byte total from disk — the size row must be exact
                var bytes = it.bytesDownloaded
                runCatching {
                    bytes = paths.sumOf { p -> com.arcane.downloads.Files.sizeOf(p.toPath()) }
                }.getOrDefault(0L)
                if (bytes <= 0L) bytes = it.bytesDownloaded
                it.copy(
                    state = "done",
                    progressPct = 1f,
                    bytesDownloaded = bytes,
                    bytesTotal = bytes,
>>>>>>> main
                    filePath = paths.firstOrNull() ?: it.filePath,
                    outputPaths = paths,
                    kind = kind,
                    errorMsg = "",
                    speedBps = 0,
                    etaSec = -1,
                )
            } else it
        }
        persist()
    }

    private fun onEngineFail(id: String, msg: String) {
        _items.value = _items.value.map {
            if (it.id == id) it.copy(state = "failed", errorMsg = msg) else it
        }
        persist()
        pump()
    }
}

/** Platform cleanup bridge (legacy Media3 artifacts; no-op for new items). */
expect suspend fun platformDownloadsRemove(item: DownloadItem)
<<<<<<< HEAD
=======

/** Platform queue kick — Android restarts the foreground notification service. */
expect fun platformDownloadsKick()
>>>>>>> main
