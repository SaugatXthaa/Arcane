package com.arcane.downloads

import com.arcane.core.store.DownloadItem
import com.arcane.core.store.DataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Download manager — the on-device download engine (fixes the old 507
 * errors: downloads run natively, straight from the CDN, no server proxy).
 * Android = Media3 DownloadService (HLS+MP4, resumable, background);
 * iOS = URLSession background downloads.
 */

object DownloadManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private const val FILE = "arcane_downloads.json"

    private val _items = MutableStateFlow<List<DownloadItem>>(emptyList())
    val items: StateFlow<List<DownloadItem>> = _items.asStateFlow()

    init {
        load()
        scope.launch { platformStart() }
    }

    private fun load() {
        val el = DataStore.readJsonElement(FILE) ?: return
        runCatching {
            val list = DataStore.json.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(DownloadItem.serializer()),
                el.toString(),
            )
            _items.value = list
        }
    }

    private fun persist() {
        val ser = kotlinx.serialization.builtins.ListSerializer(DownloadItem.serializer())
        DataStore.writeTextSync(FILE, DataStore.json.encodeToString(ser, _items.value))
    }

    fun queue(item: DownloadItem) {
        if (_items.value.any { it.anilistId == item.anilistId && it.episode == item.episode && it.audio == item.audio }) return
        _items.value = listOf(item) + _items.value
        persist()
        scope.launch { platformEnqueue(item) }
    }

    fun update(item: DownloadItem) {
        _items.value = _items.value.map { if (it.id == item.id) item else it }
        persist()
    }

    fun updateByPlatform(platformId: String, transform: (DownloadItem) -> DownloadItem) {
        _items.value = _items.value.map {
            if (it.id == platformId || it.filePath == platformId) transform(it) else it
        }
        persist()
    }

    fun remove(item: DownloadItem) {
        _items.value = _items.value.filterNot { it.id == item.id }
        persist()
        scope.launch { platformRemove(item) }
    }

    fun clearFailed() {
        val failed = _items.value.filter { it.state == "failed" }
        _items.value = _items.value.filterNot { it.state == "failed" }
        persist()
        scope.launch { failed.forEach { platformRemove(it) } }
    }

    fun retry(item: DownloadItem) {
        update(item.copy(state = "queued", errorMsg = "", progressPct = 0f))
        scope.launch { platformEnqueue(item) }
    }

    fun byId(id: String): DownloadItem? = _items.value.firstOrNull { it.id == id }

    /* platform bridge */
    private suspend fun platformStart() = platformDownloadsStart()
    private suspend fun platformEnqueue(item: DownloadItem) = platformDownloadsEnqueue(item)
    private suspend fun platformRemove(item: DownloadItem) = platformDownloadsRemove(item)
}

/** Platform download engine (Media3 DownloadService on Android, URLSession on iOS). */
expect suspend fun platformDownloadsStart()
expect suspend fun platformDownloadsEnqueue(item: DownloadItem)
expect suspend fun platformDownloadsRemove(item: DownloadItem)
