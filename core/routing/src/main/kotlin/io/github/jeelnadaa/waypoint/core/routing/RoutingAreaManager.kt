package io.github.jeelnadaa.waypoint.core.routing

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

/** A downloadable region with what this phone has of it. */
data class AreaEntry(val area: RoutingArea, val installedVersion: Int?, val progress: Float? = null, val error: AreaError? = null) {
    val installed: Boolean get() = installedVersion != null
    val updateAvailable: Boolean get() = installedVersion != null && installedVersion < area.version
}

data class AreasState(
    val entries: List<AreaEntry> = emptyList(),
    /** Regions on the phone, including ones no longer listed in the catalog. */
    val installed: List<InstalledArea> = emptyList(),
    val loading: Boolean = false,
    val catalogError: AreaError? = null,
)

/** Keeps the region list, runs downloads and tells the router when the installed regions change. */
class RoutingAreaManager(
    private val catalog: RoutingCatalog,
    private val installer: RoutingAreaInstaller,
    private val scope: CoroutineScope,
) {
    // Without internet the list is what is on the phone.
    private var available: List<RoutingArea> = installer.installed().map { it.area }
    private val _state = MutableStateFlow(installer.installed().let { have -> AreasState(have.map { AreaEntry(it.area, it.area.version) }, have) })
    val state: StateFlow<AreasState> = _state.asStateFlow()
    private val jobs = java.util.concurrent.ConcurrentHashMap<String, Job>()

    fun refresh(): Job = scope.launch {
        _state.update { it.copy(loading = true) }
        runCatching { catalog.fetch() }
            .onSuccess { available = it; publish(null) }
            .onFailure { e -> publish((e as? RoutingAreaException)?.error ?: AreaError.NETWORK) }
    }

    fun install(area: RoutingArea): Job = jobs[area.id]?.takeIf { it.isActive } ?: scope.launch(start = CoroutineStart.LAZY) {
        set(area.id) { it.copy(progress = 0f, error = null) }
        val result = runCatching { installNewest(area) }
        val error = when (val e = result.exceptionOrNull()) {
            null, is kotlin.coroutines.cancellation.CancellationException -> null
            is RoutingAreaException -> e.error
            else -> AreaError.NETWORK
        }
        // Off the list first: whoever sees the result and asks again gets a new download, not this one that is over.
        jobs.remove(area.id, coroutineContext.job)
        publish(_state.value.catalogError) { if (it.area.id == area.id) it.copy(progress = null, error = error) else it }
    }.also { jobs[area.id] = it; it.start() }

    /** A release keeps only its newest files, so an older list leads nowhere: then the list is asked for again. */
    private suspend fun installNewest(area: RoutingArea) {
        val onProgress = { p: Float -> set(area.id) { e -> e.copy(progress = p.coerceIn(0f, 1f)) } }
        try {
            installer.install(area, onProgress)
        } catch (e: RoutingAreaException) {
            if (e.error != AreaError.NETWORK && e.error != AreaError.CHECKSUM) throw e
            val list = runCatching { catalog.fetch() }.getOrNull() ?: throw e
            available = list
            publish(null)
            installer.install(list.firstOrNull { it.id == area.id && it.tarSha256 != area.tarSha256 } ?: throw e, onProgress)
        }
    }

    /** Stops a download; what has arrived is used the next time. */
    fun stop(id: String) { jobs[id]?.cancel() }

    fun remove(id: String) {
        installer.remove(id)
        publish(_state.value.catalogError)
    }

    private fun publish(catalogError: AreaError?, change: (AreaEntry) -> AreaEntry = { it }) {
        val have = installer.installed()
        _state.update { old ->
            AreasState(
                entries = available.map { a ->
                    val prev = old.entries.firstOrNull { it.area.id == a.id }
                    change(AreaEntry(a, have.firstOrNull { it.area.id == a.id }?.area?.version, prev?.progress, prev?.error))
                },
                installed = have,
                catalogError = catalogError,
            )
        }
    }

    private fun set(id: String, change: (AreaEntry) -> AreaEntry) = _state.update { s ->
        s.copy(entries = s.entries.map { if (it.area.id == id) change(it) else it })
    }
}
