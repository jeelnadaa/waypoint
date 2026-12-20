package io.github.jeelnadaa.waypoint.core.routing

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
    private val _state = MutableStateFlow(AreasState(installed = installer.installed()))
    val state: StateFlow<AreasState> = _state.asStateFlow()
    private var available: List<RoutingArea> = emptyList()
    private val jobs = mutableMapOf<String, Job>()

    fun refresh(): Job = scope.launch {
        _state.update { it.copy(loading = true) }
        runCatching { catalog.fetch() }
            .onSuccess { available = it; publish(null) }
            .onFailure { e -> publish((e as? RoutingAreaException)?.error ?: AreaError.NETWORK) }
    }

    fun install(area: RoutingArea): Job = jobs[area.id]?.takeIf { it.isActive } ?: scope.launch {
        set(area.id) { it.copy(progress = 0f, error = null) }
        val result = runCatching { installer.install(area) { p -> set(area.id) { e -> e.copy(progress = p.coerceIn(0f, 1f)) } } }
        val error = (result.exceptionOrNull() as? RoutingAreaException)?.error ?: result.exceptionOrNull()?.let { AreaError.NETWORK }
        publish(_state.value.catalogError)
        set(area.id) { it.copy(progress = null, error = error) }
    }.also { jobs[area.id] = it }

    fun remove(id: String) {
        installer.remove(id)
        publish(_state.value.catalogError)
    }

    private fun publish(catalogError: AreaError?) {
        val have = installer.installed()
        _state.update { old ->
            AreasState(
                entries = available.map { a ->
                    val prev = old.entries.firstOrNull { it.area.id == a.id }
                    AreaEntry(a, have.firstOrNull { it.area.id == a.id }?.area?.version, prev?.progress, prev?.error)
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
