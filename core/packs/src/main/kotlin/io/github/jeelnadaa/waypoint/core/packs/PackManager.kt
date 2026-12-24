package io.github.jeelnadaa.waypoint.core.packs

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

/** A catalog entry with what this phone has of it. */
data class PackEntry(val info: PackInfo, val installedVersion: Int?, val progress: Float? = null, val error: PackError? = null) {
    val installed: Boolean get() = installedVersion != null
    val updateAvailable: Boolean get() = installedVersion != null && installedVersion < info.version
}

data class PacksState(
    val entries: List<PackEntry> = emptyList(),
    val loading: Boolean = false,
    /** The catalog could not be read (offline, server error). */
    val catalogError: PackError? = null,
) {
    fun of(kind: PackKind) = entries.filter { it.info.kind == kind }
    fun find(kind: PackKind, id: String) = entries.firstOrNull { it.info.kind == kind && it.info.id == id }
}

/** Keeps the downloadable-pack list and runs installs; [onChanged] reloads themes or voices afterwards. */
class PackManager(
    private val catalog: PackCatalog,
    private val installer: PackInstaller,
    private val scope: CoroutineScope,
    private val onChanged: (PackKind) -> Unit,
) {
    private val _state = MutableStateFlow(PacksState())
    val state: StateFlow<PacksState> = _state.asStateFlow()
    private val jobs = java.util.concurrent.ConcurrentHashMap<String, Job>()
    private var available: List<PackInfo> = emptyList()

    fun refresh(): Job = scope.launch {
        _state.update { it.copy(loading = true) }
        runCatching { catalog.fetch() }
            .onSuccess { list -> available = list; publish(catalogError = null) }
            .onFailure { e -> publish(catalogError = (e as? PackException)?.error ?: PackError.NETWORK) }
    }

    fun install(info: PackInfo): Job = jobs[info.key]?.takeIf { it.isActive } ?: scope.launch(start = CoroutineStart.LAZY) {
        setEntry(info.key) { it.copy(progress = 0f, error = null) }
        val result = runCatching { installNewest(info) }
        val error = (result.exceptionOrNull() as? PackException)?.error ?: result.exceptionOrNull()?.let { PackError.NETWORK }
        // Off the list first: whoever sees the result and asks again gets a new download, not this one that is over.
        jobs.remove(info.key, coroutineContext.job)
        publish(catalogError = _state.value.catalogError) { if (it.info.key == info.key) it.copy(progress = null, error = error) else it }
        if (error == null) onChanged(info.kind)
    }.also { jobs[info.key] = it; it.start() }

    /** New versions replace the old file, so with an older list the download is refused: then the list is asked for again. */
    private suspend fun installNewest(info: PackInfo) {
        val onProgress = { p: Float -> setEntry(info.key) { it.copy(progress = p.coerceIn(0f, 1f)) } }
        try {
            installer.install(info, onProgress)
        } catch (e: PackException) {
            if (e.error != PackError.NETWORK && e.error != PackError.CHECKSUM) throw e
            val list = runCatching { catalog.fetch() }.getOrNull() ?: throw e
            available = list
            publish(catalogError = null)
            installer.install(list.firstOrNull { it.key == info.key && it.sha256 != info.sha256 } ?: throw e, onProgress)
        }
    }

    fun remove(kind: PackKind, id: String) {
        installer.remove(kind, id)
        publish(catalogError = _state.value.catalogError)
        onChanged(kind)
    }

    /** Installs [id] if the catalog has it and it is missing (e.g. the voice of a world the owner just picked). */
    suspend fun ensure(kind: PackKind, id: String) {
        if (available.isEmpty()) refresh().join()
        val entry = _state.value.find(kind, id) ?: return
        if (!entry.installed || entry.updateAvailable) install(entry.info).join()
    }

    /** Brings what is already on the phone up to date. */
    suspend fun updateInstalled() {
        refresh().join()
        _state.value.entries.filter { it.updateAvailable && it.progress == null }.forEach { install(it.info).join() }
    }

    private fun publish(catalogError: PackError?, change: (PackEntry) -> PackEntry = { it }) {
        val have = installer.installed()
        _state.update { old ->
            PacksState(
                entries = available.map { info ->
                    val prev = old.find(info.kind, info.id)
                    change(PackEntry(info, have[info.key], prev?.progress, prev?.error))
                },
                loading = false,
                catalogError = catalogError,
            )
        }
    }

    private fun setEntry(key: String, change: (PackEntry) -> PackEntry) = _state.update { s ->
        s.copy(entries = s.entries.map { if (it.info.key == key) change(it) else it })
    }
}
