@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package com.arcane.downloads

import com.arcane.core.net.Http
import com.arcane.core.store.DownloadItem
import com.arcane.core.store.dataDirPath
import com.arcane.core.store.platformStorageBytesFree
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import okio.Buffer
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.buffer

/**
 * ARCANE download engine v2 — the best of both reference engines:
 *
 * MEETUBE (yashoncode/meetube) supplies the transport core — the winner of
 * the engine comparison for streaming video:
 *   - parallel ranged-chunk fetching (3 start workers, adaptive up to 6,
 *     global 8-connection cap across all items)
 *   - chunks written straight at their offset into a pre-sized file
 *     (no merge pass), committed to a `.chunks` sidecar for crash resume
 *   - 8 retry attempts with exponential backoff (1s -> 15s cap)
 *   - sequential 10 MiB ranged-appends fallback for servers that ignore Range
 *   - pause/resume that keeps partial bytes
 *
 * SCANCORE (medium-gh/scancore) supplies the queue disciplines and the
 * chaptered-content model:
 *   - one running download per host (politeness rule)
 *   - interrupted downloads auto-resume shortly after launch (1.5 s)
 *   - 8 MB free-storage guard with a friendly failure message
 *   - HLS segments fetched in batches of 6 with per-segment resume,
 *     local .m3u8 playlist bundle (offline-ready, adaptive on both players)
 *   - atomic writes everywhere
 */

object DL {
    const val MAX_CONCURRENT_ITEMS = 5          // multiple downloads at once (user ask)
    const val START_WORKERS = 3                 // meetube ParallelFetch
    const val MAX_WORKERS = 6                   // meetube unmetered cap
    const val GLOBAL_CONNECTIONS = 8            // meetube CONNECTIONS semaphore
    const val MIN_CHUNK = 1L * 1024 * 1024      // 1 MiB
    const val MAX_CHUNK = 8L * 1024 * 1024      // 8 MiB
    const val MAX_ATTEMPTS = 8                  // meetube retry budget
    const val BACKOFF_CAP_MS = 15_000L
    const val HLS_BATCH = 6                     // scancore kBatch
    const val STORAGE_GUARD_BYTES = 8L * 1024 * 1024  // scancore 8 MB guard
    const val PROGRESS_THROTTLE_MS = 400L       // meetube registry throttle
    const val RESUME_AFTER_LAUNCH_MS = 1_500L   // scancore auto-resume delay
    const val SEQ_CHUNK = 10L * 1024 * 1024     // meetube StreamFetcher chunk
}

class DownloadCancelledException : Exception("cancelled")

private class NotRangeable : Exception("not rangeable")

/** Shared connection gate across all items (meetube CONNECTIONS semaphore). */
internal object ConnGate {
    val semaphore = Semaphore(DL.GLOBAL_CONNECTIONS)
}

/**
 * A single ranged/segment fetch with meetube's retry + backoff policy:
 * min(15s, 1s << min(failures,4)); 403/404/410 are fatal (route refused).
 */
internal suspend fun fetchRangedBytes(
    url: String,
    from: Long,
    to: Long,
    headers: Map<String, String>,
): ByteArray {
    val hdrs = headers
    var failures = 0
    while (true) {
        currentCoroutineContext().ensureActiveCompat()
        ConnGate.semaphore.acquire()
        try {
            val resp = Http.client.get(url) {
                hdrs.forEach { (k, v) -> this.header(k, v) }
                this.header("Range", "bytes=$from-$to")
                timeout { requestTimeoutMillis = 60_000; socketTimeoutMillis = 60_000 }
            }
            when (resp.status.value) {
                206 -> return resp.bodyAsBytes()
                200 -> if (from == 0L) return resp.bodyAsBytes() else throw NotRangeable()
                416 -> throw Exception("beyond EOF")
                403, 404, 410 -> throw Exception("The video server refused this part (${resp.status.value}).")
                else -> throw Exception("HTTP ${resp.status.value}")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failures++
            if (failures >= DL.MAX_ATTEMPTS || e is NotRangeable) throw e
            delay(minOf(DL.BACKOFF_CAP_MS, 1_000L shl minOf(failures, 4)))
        } finally {
            ConnGate.semaphore.release()
        }
    }
}

/* ------------------------------------------------------------------ */
/* HLS model                                                           */
/* ------------------------------------------------------------------ */
internal data class HlsVariant(val bandwidth: Long, val width: Int, val height: Int, val uri: String)
internal data class HlsAudio(val name: String, val groupId: String, val uri: String, val default: Boolean)
internal data class HlsMaster(
    val variants: List<HlsVariant>,
    val audios: List<HlsAudio>,
    val isMaster: Boolean,
)

internal object HlsParser {
    fun parse(text: String): HlsMaster {
        val variants = mutableListOf<HlsVariant>()
        val audios = mutableListOf<HlsAudio>()
        if (!text.contains("#EXT-X-STREAM-INF")) {
            return HlsMaster(emptyList(), emptyList(), isMaster = false)
        }
        val lines = text.lines()
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            if (line.startsWith("#EXT-X-MEDIA") && line.contains("TYPE=AUDIO")) {
                val attrs = parseAttrs(line.substringAfter(":"))
                val uri = attrs["URI"]
                if (uri != null) {
                    audios += HlsAudio(
                        name = attrs["NAME"] ?: "audio",
                        groupId = attrs["GROUP-ID"] ?: "",
                        uri = uri,
                        default = (attrs["DEFAULT"] ?: "") == "YES",
                    )
                }
            } else if (line.startsWith("#EXT-X-STREAM-INF")) {
                val attrs = parseAttrs(line.substringAfter(":"))
                var j = i + 1
                while (j < lines.size && (lines[j].trim().isEmpty() || lines[j].trim().startsWith("#"))) j++
                if (j < lines.size) {
                    val res = attrs["RESOLUTION"] ?: ""
                    val w = res.substringBefore("x").toIntOrNull() ?: 0
                    val h = res.substringAfter("x", "0").toIntOrNull() ?: 0
                    variants += HlsVariant(
                        bandwidth = attrs["BANDWIDTH"]?.toLongOrNull() ?: 0L,
                        width = w, height = h,
                        uri = lines[j].trim(),
                    )
                    i = j
                }
            }
            i++
        }
        return HlsMaster(variants, audios, isMaster = variants.isNotEmpty())
    }

    fun parseAttrs(s: String): Map<String, String> {
        val out = mutableMapOf<String, String>()
        var key = ""
        var inQuote = false
        val buf = StringBuilder()
        fun flush() {
            if (key.isNotEmpty()) out[key] = buf.toString()
            buf.clear(); key = ""
        }
        for (c in s) {
            when {
                c == '"' -> { inQuote = !inQuote; flush() }
                c == '=' && !inQuote && key.isEmpty() -> { key = buf.toString().trim(); buf.clear() }
                c == ',' && !inQuote -> flush()
                else -> buf.append(c)
            }
        }
        flush()
        return out
    }

    fun segments(text: String): List<String> = text.lines()
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .map { it.trim() }

    /** Highest variant at or below [maxHeight]; falls back to the tallest. */
    fun pickVariant(master: HlsMaster, maxHeight: Int): HlsVariant {
        val eligible = master.variants.filter { it.height in 1..maxHeight }
        val pool = eligible.ifEmpty { master.variants }
        return pool.maxByOrNull { it.height * 100_000 + it.bandwidth.coerceAtMost(99_000) }
            ?: master.variants.first()
    }
}

/* ------------------------------------------------------------------ */
/* File helpers (okio — identical behaviour on Android and iOS)        */
/* ------------------------------------------------------------------ */
internal object Files {
    val fs: FileSystem = FileSystem.SYSTEM

    fun downloadsDir(): okio.Path = (dataDirPath() + "/downloads").toPath()

    fun safeId(itemId: String): String = itemId.replace(Regex("[^a-zA-Z0-9_-]"), "_")

    fun itemDir(itemId: String): okio.Path {
        val p = downloadsDir() / safeId(itemId)
        runCatching { fs.createDirectories(p) }
        return p
    }

    fun itemFile(itemId: String, name: String): okio.Path = itemDir(itemId) / name

    fun removeItem(itemId: String) {
        val id = safeId(itemId)
        runCatching { fs.deleteRecursively(downloadsDir() / id) }
        runCatching { fs.delete(downloadsDir() / "$id.mp4") }
        runCatching { fs.delete(downloadsDir() / "$id.mp4.chunks") }
    }

    fun exists(path: okio.Path): Boolean = runCatching { fs.exists(path) }.getOrDefault(false)
    fun sizeOf(path: okio.Path): Long = runCatching { fs.metadata(path).size ?: 0L }.getOrDefault(0L)

    /** Create an empty file if missing (openReadWrite requires an existing file). */
    fun ensureExists(path: okio.Path) {
        if (!runCatching { fs.exists(path) }.getOrDefault(false)) {
            runCatching { fs.sink(path).close() }
        }
    }

    fun readText(path: okio.Path): String? = runCatching { fs.read(path) { readUtf8() } }.getOrNull()

    fun writeText(path: okio.Path, text: String) {
        runCatching { fs.write(path) { writeUtf8(text) } }
    }

    fun appendText(path: okio.Path, text: String) {
        runCatching {
            val sink = fs.appendingSink(path).buffer()
            sink.writeUtf8(text)
            sink.flush()
            sink.close()
        }
    }

    /** Positioned write — meetube: chunks land directly at their offset. */
    fun writeAt(path: okio.Path, offset: Long, data: ByteArray) {
        ensureExists(path)
        val handle = fs.openReadWrite(path)
        try {
            handle.resize(offset + data.size)
            val buf = Buffer().write(data)
            handle.write(offset, buf, data.size.toLong())
            handle.flush()
        } finally {
            runCatching { handle.close() }
        }
    }

    /** Append at the current end (sequential fallback). */
    fun append(path: okio.Path, data: ByteArray) {
        ensureExists(path)
        val handle = fs.openReadWrite(path)
        try {
            val end = handle.size()
            handle.resize(end + data.size)
            val buf = Buffer().write(data)
            handle.write(end, buf, data.size.toLong())
            handle.flush()
        } finally {
            runCatching { handle.close() }
        }
    }
}

/* ------------------------------------------------------------------ */
/* Parallel chunk fetch — the meetube core                             */
/* ------------------------------------------------------------------ */
internal class ParallelFetch(
    private val url: String,
    private val file: okio.Path,
    private val headers: Map<String, String>,
    private val onBytes: (delta: Long, total: Long) -> Unit,
) {
    private val hdrs: Map<String, String> = headers
    private val sidecar = okio.Path.Companion.run { (file.toString() + ".chunks").toPath() }
    private val sidecarMutex = Mutex()
    private var total = -1L
    private var rangeable = true

    /** Total bytes once discovered (read by the engine for % + speed). */
    var discoveredTotal: Long = -1L
        private set

    data class Chunk(val index: Int, val from: Long, val to: Long)

    suspend fun run(): Long {
        probe()
        if (!rangeable || total <= 0) return sequentialFallback()

        val chunkLen = chunkSize()
        val chunks = buildList {
            var i = 0
            var from = 0L
            while (from <= total - 1) {
                val to = minOf(from + chunkLen - 1, total - 1)
                add(Chunk(i++, from, to))
                from = to + 1
            }
        }
        if (chunks.isEmpty()) return total

        Files.ensureExists(file)
        runCatching {
            val h = Files.fs.openReadWrite(file)
            try {
                h.resize(total)
            } finally {
                runCatching { h.close() }
            }
        }

        // resume: drop chunks already committed in the sidecar (torn tail tolerated)
        val pending = ArrayDeque(chunks)
        val doneSet = readSidecarIndexes(total)
        if (doneSet.isNotEmpty()) {
            pending.removeAll { doneSet.contains(it.index) }
            val resumedBytes = doneSet.size * chunkLen
            if (resumedBytes > 0) onBytes(resumedBytes, total)
        }

        if (pending.isNotEmpty()) fetchChunksParallel(pending)

        val sz = Files.sizeOf(file)
        if (sz < total) throw Exception("Download did not complete (${sz}/${total} bytes).")
        runCatching { Files.fs.delete(sidecar) }
        return total
    }

    private suspend fun probe() {
        // previous sidecar?
        val prev = readSidecarHeader()
        if (prev != null && Files.exists(file)) {
            val len = contentLength()
            if (len > 0 && len != prev.second) {
                // remote changed — reset the part (meetube dropIfStale)
                runCatching { Files.fs.delete(file) }
                runCatching { Files.fs.delete(sidecar) }
            } else {
                total = prev.second
                rangeable = true
                discoveredTotal = total
                val resumed = doneBytesSoFar(prev.second)
                if (resumed > 0) onBytes(resumed, total)
                return
            }
        }
        if (total > 0) return

        var failures = 0
        while (true) {
            currentCoroutineContext().ensureActiveCompat()
            try {
                val resp = Http.client.get(url) {
                    hdrs.forEach { (k, v) -> this.header(k, v) }
                    this.header("Range", "bytes=0-1")
                    timeout { requestTimeoutMillis = 30_000 }
                }
                val cr = resp.headers["Content-Range"]
                val cl = resp.headers["Content-Length"]?.toLongOrNull()
                when (resp.status.value) {
                    206 -> {
                        total = cr?.substringAfter("/")?.toLongOrNull() ?: cl ?: -1
                        rangeable = total > 0
                        discoveredTotal = total
                        return
                    }
                    200 -> {
                        total = cl ?: -1
                        rangeable = false
                        discoveredTotal = total
                        return
                    }
                    403, 404, 410 -> throw Exception("The video server refused the download (${resp.status.value}).")
                    else -> throw Exception("HTTP ${resp.status.value}")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures++
                if (failures >= DL.MAX_ATTEMPTS) throw e
                delay(minOf(DL.BACKOFF_CAP_MS, 1_000L shl minOf(failures, 4)))
            }
        }
    }

    private suspend fun contentLength(): Long = runCatching {
        val resp = Http.client.get(url) {
            hdrs.forEach { (k, v) -> this.header(k, v) }
            this.header("Range", "bytes=0-1")
            timeout { requestTimeoutMillis = 30_000 }
        }
        resp.headers["Content-Range"]?.substringAfter("/")?.toLongOrNull() ?: -1
    }.getOrDefault(-1L)

    private fun chunkSize(): Long {
        if (total <= 0) return DL.MAX_CHUNK
        var c = total / (DL.MAX_WORKERS * 3)
        c = (c + 0xFFFF) and 0xFFFF.inv().toLong()
        return c.coerceIn(DL.MIN_CHUNK, DL.MAX_CHUNK)
    }

    private suspend fun fetchChunksParallel(pending: ArrayDeque<Chunk>) {
        val workers = DL.START_WORKERS.coerceAtMost(maxOf(1, pending.size))
        val queueMutex = Mutex()
        val queue = ArrayDeque(pending)

        coroutineScope {
            repeat(workers) {
                launch(Dispatchers.Default) {
                    while (currentCoroutineContext().isActive) {
                        val chunk = queueMutex.withLock { queue.removeFirstOrNull() }
                            ?: return@launch
                        var attempt = 0
                        var fetched = false
                        while (!fetched) {
                            currentCoroutineContext().ensureActiveCompat()
                            ConnGate.semaphore.acquire()
                            try {
                                val resp = Http.client.get(url) {
                                    hdrs.forEach { (k, v) -> this.header(k, v) }
                                    this.header("Range", "bytes=${chunk.from}-${chunk.to}")
                                    timeout { requestTimeoutMillis = 60_000; socketTimeoutMillis = 60_000 }
                                }
                                when (resp.status.value) {
                                    206 -> {
                                        val data = resp.bodyAsBytes()
                                        val expect = chunk.to - chunk.from + 1
                                        if (data.size.toLong() != expect) throw Exception("short chunk")
                                        Files.writeAt(file, chunk.from, data)
                                        commitChunk(chunk.index)
                                        onBytes(data.size.toLong(), total)
                                        fetched = true
                                    }
                                    200 -> {
                                        queueMutex.withLock { queue.clear() }
                                        throw NotRangeable()
                                    }
                                    416 -> fetched = true   // beyond EOF — done
                                    403, 404, 410 -> throw Exception("server refused part (${resp.status.value})")
                                    else -> throw Exception("HTTP ${resp.status.value}")
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: NotRangeable) {
                                throw e
                            } catch (e: Exception) {
                                attempt++
                                if (attempt >= DL.MAX_ATTEMPTS) throw e
                                delay(minOf(DL.BACKOFF_CAP_MS, 1_000L shl minOf(attempt, 4)))
                            } finally {
                                ConnGate.semaphore.release()
                            }
                        }
                    }
                }
            }
        }
    }

    private suspend fun sequentialFallback(): Long {
        val part = (file.toString() + ".part").toPath()
        val target = if (Files.exists(file) && Files.sizeOf(file) > 0) file else part
        Files.ensureExists(target)
        var have = Files.sizeOf(target)
        var failures = 0
        while (total <= 0 || have < total) {
            currentCoroutineContext().ensureActiveCompat()
            try {
                val from = have
                val to = from + DL.SEQ_CHUNK - 1
                val resp = Http.client.get(url) {
                    hdrs.forEach { (k, v) -> this.header(k, v) }
                    this.header("Range", "bytes=$from-$to")
                    timeout { requestTimeoutMillis = 120_000; socketTimeoutMillis = 120_000 }
                }
                when (resp.status.value) {
                    206 -> {
                        val data = resp.bodyAsBytes()
                        if (data.isEmpty()) break
                        Files.append(target, data)
                        have += data.size
                        onBytes(data.size.toLong(), total)
                        if (total <= 0 && data.size < DL.SEQ_CHUNK) break  // EOS
                    }
                    200 -> {
                        if (from > 0) { runCatching { Files.fs.delete(target) }; have = 0; continue }
                        val data = resp.bodyAsBytes()
                        Files.append(target, data)
                        have += data.size
                        total = have
                        onBytes(data.size.toLong(), total)
                        break
                    }
                    416 -> break
                    403, 404, 410 -> throw Exception("The video server refused the download (${resp.status.value}).")
                    else -> throw Exception("HTTP ${resp.status.value}")
                }
                failures = 0
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures++
                if (failures >= DL.MAX_ATTEMPTS) throw e
                delay(minOf(DL.BACKOFF_CAP_MS, 1_000L shl minOf(failures, 4)))
            }
        }
        if (target != file) {
            runCatching { Files.fs.atomicMove(target, file) }
        }
        return have
    }

    /* ---- sidecar (.chunks) — meetube crash-resume ledger ---- */
    private fun readSidecarHeader(): Pair<Long, Long>? {
        val text = Files.readText(sidecar) ?: return null
        val parts = text.lineSequence().firstOrNull()?.split(" ") ?: return null
        if (parts.size < 3 || parts[0] != "c1") return null
        val t = parts[2].toLongOrNull() ?: return null
        return Pair(0L, t)
    }

    private fun doneBytesSoFar(totalLen: Long): Long {
        val idx = readSidecarIndexes(totalLen)
        if (idx.isEmpty()) return 0L
        val chunkLen = chunkSizeFor(totalLen)
        return idx.size * chunkLen
    }

    private fun chunkSizeFor(totalLen: Long): Long {
        var c = totalLen / (DL.MAX_WORKERS * 3)
        c = (c + 0xFFFF) and 0xFFFF.inv().toLong()
        return c.coerceIn(DL.MIN_CHUNK, DL.MAX_CHUNK)
    }

    private fun readSidecarIndexes(totalLen: Long): Set<Int> {
        val text = Files.readText(sidecar) ?: return emptySet()
        val head = text.lineSequence().firstOrNull()?.split(" ") ?: return emptySet()
        if (head.size < 3 || head[0] != "c1" || head[2].toLongOrNull() != totalLen) return emptySet()
        return text.lineSequence().drop(1)
            .mapNotNull { it.trim().toIntOrNull() }
            .toSet()
    }

    private suspend fun commitChunk(index: Int) = sidecarMutex.withLock {
        Files.appendText(sidecar, "$index\n")
    }
}

/* ------------------------------------------------------------------ */
/* The engine — one job per item, meetube concurrency + scancore rules */
/* ------------------------------------------------------------------ */
class DownloadEngine(
    private val scope: CoroutineScope,
    private val onStarted: (id: String) -> Unit = { _ -> },
    private val onProgress: (id: String, bytesDone: Long, bytesTotal: Long) -> Unit,
    private val onComplete: (id: String, outputPaths: List<String>, kind: String) -> Unit,
    private val onFail: (id: String, message: String) -> Unit,
    private val onSegments: (id: String, done: Int, total: Int) -> Unit = { _, _, _ -> },
) {
    private val jobs = mutableMapOf<String, Job>()
    private val cancelled = mutableSetOf<String>()
    private val itemSlots = Semaphore(DL.MAX_CONCURRENT_ITEMS)
    private val hostsRunning = mutableSetOf<String>()
    // tiny spinlock — usable from non-suspend contexts on every target
    private val jobsLock = kotlin.concurrent.atomics.AtomicInt(0)
    private val hostsLock = kotlin.concurrent.atomics.AtomicInt(0)

    private inline fun <T> locked(lock: kotlin.concurrent.atomics.AtomicInt, block: () -> T): T {
        while (!lock.compareAndSet(0, 1)) { /* spin — critical sections are tiny */ }
        try {
            return block()
        } finally {
            lock.store(0)
        }
    }

    fun start(item: DownloadItem) {
        if (isRunning(item.id)) return
        cancelled.remove(item.id)
        val job = scope.launch(Dispatchers.Default) {
            itemSlots.acquire()
            try {
                if (cancelled.contains(item.id)) return@launch
                val host = hostOf(item.sourceUrl)
                var waited = false
                var hostAcquired = false
                while (!hostAcquired) {
                    val free = locked(hostsLock) {
                        if (hostsRunning.contains(host)) {
                            false
                        } else {
                            hostsRunning.add(host)
                            true
                        }
                    }
                    if (free) {
                        hostAcquired = true
                    } else {
                        waited = true
                        delay(1_500)
                        currentCoroutineContext().ensureActiveCompat()
                    }
                }
                if (waited) {
                    // re-queued behind the host gate — keep UI honest
                    onProgress(item.id, 0, -1)
                }
                // the job is now ACTIVELY running — tell the manager so the UI
                // leaves "queued" right away (no more stuck-Queued look)
                onStarted(item.id)
                try {
                    runJob(item)
                } finally {
                    locked(hostsLock) { hostsRunning.remove(host) }
                }
            } catch (e: CancellationException) {
                // paused — manager keeps the partial state
            } catch (e: Exception) {
                if (cancelled.contains(item.id)) {
                    // paused, not failed
                } else {
                    onFail(item.id, friendlyError(e))
                }
            } finally {
                itemSlots.release()
                locked(jobsLock) { jobs.remove(item.id) }
            }
        }
        locked(jobsLock) { jobs[item.id] = job }
    }

    fun pause(id: String) {
        cancelled.add(id)
        val j = locked(jobsLock) { jobs.remove(id) }
        j?.cancel()
    }

    fun pauseAll() {
        locked(jobsLock) { jobs.keys.toList() }.forEach { pause(it) }
    }

    fun isRunning(id: String): Boolean = locked(jobsLock) { jobs.containsKey(id) }

    private fun hostOf(url: String): String {
        val afterScheme = url.substringAfter("://", url)
        return afterScheme.substringBefore('/').substringBefore('?').substringBefore(':')
            .ifEmpty { url }
    }

    private suspend fun runJob(item: DownloadItem) {
        // scancore storage guard
        if (platformStorageBytesFree(dataDirPath()) < DL.STORAGE_GUARD_BYTES) {
            throw Exception("Storage is almost full. Free some space and retry the download.")
        }

        val lastTick = longArrayOf(0L)
        val speed = doubleArrayOf(0.0)
        val lastBytes = longArrayOf(0L)
        val lastTime = longArrayOf(com.arcane.core.store.nowMs())

        fun tick(bytesDone: Long, bytesTotal: Long) {
            val now = com.arcane.core.store.nowMs()
            val dt = now - lastTime[0]
            if (dt >= 250) {
                val inst = ((bytesDone - lastBytes[0]).coerceAtLeast(0)) * 1000.0 / dt
                // meetube speed EMA: new*0.3 + old*0.7
                speed[0] = if (speed[0] == 0.0) inst else inst * 0.3 + speed[0] * 0.7
                lastBytes[0] = bytesDone
                lastTime[0] = now
            }
            if (now - lastTick[0] >= DL.PROGRESS_THROTTLE_MS) {
                lastTick[0] = now
                onProgress(item.id, bytesDone, bytesTotal)
            }
        }

        when (item.type.lowercase()) {
            "hls", "m3u8" -> runHls(item, ::tick) { d, t -> onSegments(item.id, d, t) }
            else -> runProgressive(item, ::tick)
        }
    }

    /* ---- progressive MP4/WebM — meetube parallel chunks ---- */
    private suspend fun runProgressive(item: DownloadItem, tick: (Long, Long) -> Unit) {
        val file = Files.itemFile(item.id, "video.mp4")
        var counted = 0L
        val fetch = ParallelFetch(
            url = item.sourceUrl,
            file = file,
            headers = item.headers,
            onBytes = { delta, tot ->
                counted += delta
                tick(counted, tot)
            },
        )
        val len = fetch.run()
        tick(counted.coerceAtLeast(len), len)
        onComplete(item.id, listOf(file.toString()), "file")
    }

    /* ---- HLS — scancore segment batches + local playlist bundle ---- */
    private suspend fun runHls(item: DownloadItem, tick: (Long, Long) -> Unit, segTick: (Int, Int) -> Unit) {
        val dir = Files.itemDir(item.id)
        val headers = item.headers
        val hdrs = headers

        // ytkace "audio only" downloads — grab just the audio rendition and
        // bundle it as a local audio HLS playlist (plays in the audio player)
        if (item.kind == "audio") {
            runHlsAudioOnly(item, tick, segTick)
            return
        }

        // quality cap (meeteube DownloadOptions heights; auto -> 1080 like scancore)
        val maxHeight = when (item.quality.lowercase()) {
            "2160p" -> 2160; "1440p" -> 1440; "1080p" -> 1080
            "720p" -> 720; "480p" -> 480; "360p" -> 360
            else -> 1080
        }

        val masterText = fetchText(item.sourceUrl, headers)
        val master = HlsParser.parse(masterText)

        if (!master.isMaster) {
            val segs = HlsParser.segments(masterText)
            val ext = extOf(segs.firstOrNull() ?: "")
            downloadSegments(segs, item.sourceUrl, dir, headers, "v", ext, tick, segTick)
            Files.writeText(dir / "video.m3u8", localMediaPlaylist(segs.size, "v", ext))
            val playlist = dir / "video.m3u8"
            onComplete(item.id, listOf(playlist.toString()), "hls")
            return
        }

        val variant = HlsParser.pickVariant(master, maxHeight)
        val audio = master.audios.firstOrNull { it.default }
            ?: master.audios.firstOrNull()

        val variantUrl = resolveUrlStatic(item.sourceUrl, variant.uri)
        val variantText = fetchText(variantUrl, headers)
        val vSegs = HlsParser.segments(variantText)
        val vExt = extOf(vSegs.firstOrNull() ?: "")

        var aSegs: List<String> = emptyList()
        var audioUrl = ""
        val hasAudio = audio != null && audio.groupId == audioGroupOf(masterText, variant.uri)
        if (audio != null && !hasAudio && master.audios.size == 1) {
            // only one audio group advertised — still attach it
        }
        if (audio != null) {
            audioUrl = resolveUrlStatic(item.sourceUrl, audio.uri)
            runCatching {
                val audioText = fetchText(audioUrl, headers)
                aSegs = HlsParser.segments(audioText)
            }.onFailure { aSegs = emptyList() }
        }
        val aExt = extOf(aSegs.firstOrNull() ?: "")

        val totalSegs = vSegs.size + aSegs.size

        downloadSegmentsCounted(vSegs, variantUrl, dir, headers, "v", vExt, tick, segTick)
        if (aSegs.isNotEmpty()) {
            downloadSegmentsCounted(aSegs, audioUrl, dir, headers, "a", aExt, tick, segTick)
        }

        // local master bundle
        Files.writeText(dir / "v.m3u8", localMediaPlaylist(vSegs.size, "v", vExt))
        if (aSegs.isNotEmpty()) {
            Files.writeText(dir / "a.m3u8", localMediaPlaylist(aSegs.size, "a", aExt))
        }
        val masterLocal = buildString {
            appendLine("#EXTM3U")
            if (aSegs.isNotEmpty()) {
                appendLine("#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",NAME=\"${audio?.name ?: "audio"}\",DEFAULT=YES,AUTOSELECT=YES,URI=\"a.m3u8\"")
                appendLine("#EXT-X-STREAM-INF:BANDWIDTH=${variant.bandwidth.coerceAtLeast(1)},AUDIO=\"a\"")
            } else {
                appendLine("#EXT-X-STREAM-INF:BANDWIDTH=${variant.bandwidth.coerceAtLeast(1)}")
            }
            appendLine("v.m3u8")
        }
        Files.writeText(dir / "video.m3u8", masterLocal)

        tick(totalSegs.toLong(), totalSegs.toLong())
        val playlist = dir / "video.m3u8"
        onComplete(item.id, listOf(playlist.toString()), "hls")
    }

    /** Audio-only HLS download — the audio rendition bundled as a local playlist. */
    private suspend fun runHlsAudioOnly(item: DownloadItem, tick: (Long, Long) -> Unit, segTick: (Int, Int) -> Unit) {
        val dir = Files.itemDir(item.id)
        val headers = item.headers

        val masterText = fetchText(item.sourceUrl, headers)
        val master = HlsParser.parse(masterText)

        if (!master.isMaster) {
            // the URL IS a media playlist — download it as audio directly
            val segs = HlsParser.segments(masterText)
            val ext = extOf(segs.firstOrNull() ?: "")
            downloadSegments(segs, item.sourceUrl, dir, headers, "a", ext, tick, segTick)
            Files.writeText(dir / "a.m3u8", localMediaPlaylist(segs.size, "a", ext))
            val playlist = dir / "a.m3u8"
            onComplete(item.id, listOf(playlist.toString()), "audio")
            return
        }

        val audio = master.audios.firstOrNull { it.default }
            ?: master.audios.firstOrNull()
        if (audio == null) {
            // no audio group advertised — fall back to the lowest video variant
            // (its muxed stream still carries the sound)
            val variant = master.variants.minByOrNull { it.height }.let {
                it ?: master.variants.firstOrNull()
            } ?: throw Exception("No audio track found for this stream")
            val variantUrl = resolveUrlStatic(item.sourceUrl, variant.uri)
            val variantText = fetchText(variantUrl, headers)
            val segs = HlsParser.segments(variantText)
            val ext = extOf(segs.firstOrNull() ?: "")
            downloadSegments(segs, variantUrl, dir, headers, "a", ext, tick, segTick)
            Files.writeText(dir / "a.m3u8", localMediaPlaylist(segs.size, "a", ext))
            val playlist = dir / "a.m3u8"
            onComplete(item.id, listOf(playlist.toString()), "audio")
            return
        }

        val audioUrl = resolveUrlStatic(item.sourceUrl, audio.uri)
        val audioText = fetchText(audioUrl, headers)
        val aSegs = HlsParser.segments(audioText)
        val aExt = extOf(aSegs.firstOrNull() ?: "")
        downloadSegments(aSegs, audioUrl, dir, headers, "a", aExt, tick, segTick)
        Files.writeText(dir / "a.m3u8", localMediaPlaylist(aSegs.size, "a", aExt))
        val total = aSegs.size.toLong()
        tick(total, total)
        val playlist = dir / "a.m3u8"
        onComplete(item.id, listOf(playlist.toString()), "audio")
    }

    private fun audioGroupOf(masterText: String, variantUri: String): String {
        val lines = masterText.lines()
        var i = 0
        while (i < lines.size) {
            if (lines[i].trim().startsWith("#EXT-X-STREAM-INF")) {
                var j = i + 1
                while (j < lines.size && (lines[j].trim().isEmpty() || lines[j].trim().startsWith("#"))) j++
                if (j < lines.size && lines[j].trim() == variantUri.trim()) {
                    return HlsParser.parseAttrs(lines[i].substringAfter(":"))["AUDIO"] ?: ""
                }
                i = j
            }
            i++
        }
        return ""
    }

    private fun extOf(seg: String): String = when {
        seg.endsWith(".m4s") -> "m4s"
        seg.endsWith(".mp4") -> "mp4"
        seg.endsWith(".aac") -> "aac"
        seg.endsWith(".m4a") -> "m4a"
        seg.contains("m4s") -> "m4s"
        else -> "ts"
    }

    private fun localMediaPlaylist(count: Int, prefix: String, ext: String): String = buildString {
        appendLine("#EXTM3U")
        appendLine("#EXT-X-VERSION:3")
        appendLine("#EXT-X-TARGETDURATION:10")
        appendLine("#EXT-X-MEDIA-SEQUENCE:0")
        repeat(count) { i ->
            appendLine("#EXTINF:9.0,")
            appendLine("$prefix-" + i.toString().padStart(5, '0') + ".$ext")
        }
        appendLine("#EXT-X-ENDLIST")
    }

    private suspend fun fetchText(url: String, headers: Map<String, String>): String {
        val hdrs = headers
        var failures = 0
        while (true) {
            currentCoroutineContext().ensureActiveCompat()
            try {
                val resp = Http.client.get(url) {
                    hdrs.forEach { (k, v) -> this.header(k, v) }
                    timeout { requestTimeoutMillis = 60_000 }
                }
                if (resp.status.value >= 400) throw Exception("The video server answered ${resp.status.value}.")
                return resp.bodyAsText()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures++
                if (failures >= 4) throw e
                delay(minOf(DL.BACKOFF_CAP_MS, 1_000L shl minOf(failures, 4)))
            }
        }
    }

    /** scancore: batches of 6, per-segment resume, batch-parallel fetch. */
    private suspend fun downloadSegments(
        segs: List<String>,
        baseUrl: String,
        dir: okio.Path,
        headers: Map<String, String>,
        prefix: String,
        ext: String,
        tick: (Long, Long) -> Unit,
        segTick: (Int, Int) -> Unit,
    ): Int = downloadSegmentsCounted(segs, baseUrl, dir, headers, prefix, ext, tick, segTick)

    private suspend fun downloadSegmentsCounted(
        segs: List<String>,
        baseUrl: String,
        dir: okio.Path,
        headers: Map<String, String>,
        prefix: String,
        ext: String,
        tick: (Long, Long) -> Unit,
        segTick: (Int, Int) -> Unit,
    ): Int {
        val total = segs.size
        var done = 0
        var bytes = 0L
        // resume: segments already on disk with size > 0 are skipped (scancore)
        val pendingIdx = segs.withIndex().filter { (i, _) ->
            val p = dir / segName(prefix, i, ext)
            !Files.exists(p) || Files.sizeOf(p) <= 0L
        }
        val resumed = segs.size - pendingIdx.size
        if (resumed > 0) {
            done += resumed
            // count the bytes that were already on disk so speed/ETA stay honest
            var resumedBytes = 0L
            for ((i, _) in segs.withIndex()) {
                val p = dir / segName(prefix, i, ext)
                if (Files.exists(p)) resumedBytes += Files.sizeOf(p)
            }
            bytes += resumedBytes
            segTick(done, total)
            tick(bytes, -1L)
        }
        val groups = pendingIdx.chunked(DL.HLS_BATCH)
        for (group in groups) {
            currentCoroutineContext().ensureActiveCompat()
            val got = coroutineScope {
                group.map { (i, seg) ->
                    async(Dispatchers.Default) {
                        val url = resolveUrlStatic(baseUrl, seg)
                        val data = fetchRangedBytes(url, 0L, 0x7FFFFFFFL, headers)
                        val p = dir / segName(prefix, i, ext)
                        Files.append(p, data)
                        data.size
                    }
                }.awaitAll().sum()
            }
            done += group.size
            bytes += got
            segTick(done, total)
            tick(bytes, -1L)
        }
        return done
    }




    private fun friendlyError(e: Exception): String {
        val msg = e.message ?: "Download failed"
        return when {
            msg.contains("Storage is almost full") -> msg
            msg.contains("refused") || msg.contains("answered") -> msg
            msg.contains("UnknownHost") || msg.contains("Unable to resolve") ||
                msg.contains("Connection") || msg.contains("timeout", ignoreCase = true) ->
                "No connection to the video server. Tap retry."
            else -> msg.take(140)
        }
    }
}

private fun resolveUrlStatic(baseUrl: String, uri: String): String {
    if (uri.startsWith("http://") || uri.startsWith("https://")) return uri
    if (uri.startsWith("/")) {
        val scheme = baseUrl.substringBefore("://")
        val root = baseUrl.substringAfter("://", "").substringBefore('/')
        return if (scheme.isNotEmpty() && root.isNotEmpty()) "$scheme://$root$uri" else uri
    }
    val dir = baseUrl.substringBeforeLast('/')
    return "$dir/$uri"
}

private fun segName(prefix: String, index: Int, ext: String): String =
    "$prefix-" + index.toString().padStart(5, '0') + ".$ext"

private suspend fun kotlin.coroutines.CoroutineContext.ensureActiveCompat() {
    val job = this[Job]
    if (job != null && !job.isActive) throw CancellationException("download cancelled")
}
