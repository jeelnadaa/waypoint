package io.github.jeelnadaa.waypoint.core.map

import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class OfflineTilesState(
    /** What can be downloaded. */
    val maps: List<BaseMap> = emptyList(),
    val buildings: List<BuildingArea> = emptyList(),
    /** Complete base maps on the phone. */
    val installedMaps: List<BaseMap> = emptyList(),
    /** Every complete file on the phone, by name. */
    val files: Map<String, File> = emptyMap(),
    /** Files still to come (the first is being fetched), and how many bytes of that first one are here. */
    val queue: List<TileFile> = emptyList(),
    val current: Long = 0,
    val error: TilesError? = null,
    val loading: Boolean = false,
) {
    /** The newest file of each building square on the phone. */
    internal val squaresOnPhone: Map<Long, File> by lazy {
        files.values.mapNotNull { f -> TileStore.square(f.name)?.let { (version, key) -> Triple(version, key, f) } }
            .sortedBy { it.first }.associate { it.second to it.third }
    }
    internal val squaresOnline: Map<Long, BuildingSquare> by lazy { buildings.flatMap { it.cells }.associateBy { squareKey(it.x, it.y) } }

    fun missing(wanted: List<TileFile>): List<TileFile> = wanted.filter { it.file !in files }

    fun isComplete(wanted: List<TileFile>): Boolean = wanted.isNotEmpty() && missing(wanted).isEmpty()

    fun isDownloading(wanted: List<TileFile>): Boolean {
        if (queue.isEmpty()) return false
        val coming = queue.mapTo(HashSet()) { it.file }
        return wanted.any { it.file in coming }
    }

    /** How much of [wanted] is on the phone, 0..1. */
    fun fraction(wanted: List<TileFile>): Float {
        val total = wanted.sumOf { it.size }
        if (total <= 0) return 0f
        val fetching = queue.firstOrNull()?.file
        val here = wanted.sumOf { if (it.file in files) it.size else if (it.file == fetching) current else 0L }
        return (here.toFloat() / total).coerceIn(0f, 1f)
    }

    /** The files that bring what is on the phone up to date: newer base maps, and newer versions of the squares that are here. */
    val updates: List<TileFile> by lazy {
        maps.filter { m -> installedMaps.any { it.id == m.id && it.version < m.version } }.flatMap { missing(it.parts) } +
            buildings.flatMap { it.cells }.filter { c ->
                val here = squaresOnPhone[squareKey(c.x, c.y)]?.name?.let(TileStore::square)?.first
                here != null && here < (TileStore.square(c.file)?.first ?: 0)
            }
    }

    /** Those of [wanted] that are here in an older version. */
    fun updatesOf(wanted: List<TileFile>): List<TileFile> = if (updates.isEmpty()) updates else updates.mapTo(HashSet()) { it.file }.let { u -> wanted.filter { it.file in u } }

    /** Those of [cells] that are here, in whichever version. */
    fun onPhone(cells: List<BuildingSquare>): List<BuildingSquare> = cells.filter { squareKey(it.x, it.y) in squaresOnPhone }

    /** Building squares that touch a box on the map. */
    fun squaresIn(south: Double, west: Double, north: Double, east: Double): List<BuildingSquare> =
        (TileMath.tileX(west, SQUARE_ZOOM)..TileMath.tileX(east, SQUARE_ZOOM)).flatMap { x ->
            (TileMath.tileY(north, SQUARE_ZOOM)..TileMath.tileY(south, SQUARE_ZOOM)).mapNotNull { y -> squaresOnline[squareKey(x, y)] }
        }

    /** The squares within a day trip of [p]. */
    fun squaresAround(p: GeoPoint): List<BuildingSquare> = squaresIn(p.lat - AROUND, p.lon - AROUND, p.lat + AROUND, p.lon + AROUND)

    private companion object {
        const val AROUND = 0.6
    }
}

/** Downloads whole countries of map and buildings, one file after another (SPEC.md §4.2, §5.3). */
class OfflineTiles(
    private val store: TileStore,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val askAgainMs: Long = 10_000,
    /** A base map has arrived: fetch what else it needs without internet (its letters). */
    private val onMapInstalled: suspend () -> Unit = {},
) {
    private val _state = MutableStateFlow(OfflineTilesState())
    val state: StateFlow<OfflineTilesState> = _state
    private var job: Job? = null
    private var failures = 0

    init {
        scope.launch {
            val saved = withContext(Dispatchers.IO) { OfflineTilesState(store.savedMaps(), store.savedBuildings(), store.installedMaps(), store.files()) }
            _state.update { s ->
                s.copy(maps = s.maps.ifEmpty { saved.maps }, buildings = s.buildings.ifEmpty { saved.buildings }, installedMaps = saved.installedMaps, files = saved.files + s.files)
            }
        }
    }

    /** Asks for the lists again when they are older than a day, or [now]. */
    fun refresh(now: Boolean = false) {
        if (_state.value.loading && !now) return
        _state.update { it.copy(loading = true) }
        scope.launch {
            val fresh = !now && withContext(Dispatchers.IO) { store.savedMaps().isNotEmpty() && store.savedBuildings().isNotEmpty() && clock() - store.savedAt() < DAY_MS }
            if (fresh) return@launch _state.update { it.copy(loading = false) }
            // One list may be there without the other.
            val maps = runCatching { store.fetchMaps() }
            val buildings = runCatching { store.fetchBuildings() }
            val e = maps.exceptionOrNull() ?: buildings.exceptionOrNull()
            _state.update {
                it.copy(
                    loading = false, maps = maps.getOrDefault(it.maps), buildings = buildings.getOrDefault(it.buildings),
                    error = e?.let { x -> (x as? TilesException)?.error ?: TilesError.NETWORK },
                )
            }
            // The map shows no extra buildings without their list, and a phone that never had one cannot use an older one.
            if (e == null) failures = 0
            else if (_state.value.buildings.isEmpty() && buildings.isFailure && failures < MOST_FAILURES) {
                val wait = (askAgainMs shl failures++).coerceAtMost(MOST_ASK_MS)
                scope.launch {
                    delay(wait)
                    if (_state.value.buildings.isEmpty()) refresh()
                }
            }
        }
    }

    /** Adds these files to the download. Those already on the phone are skipped. */
    fun download(files: List<TileFile>) {
        _state.update { s ->
            val queued = s.queue.mapTo(HashSet()) { it.file }
            s.copy(queue = s.queue + s.missing(files).filter { queued.add(it.file) }, error = null)
        }
        if (job?.isActive == true) return
        job = scope.launch {
            try {
                // Every part may be here already, when the app was closed at the last moment.
                finishMaps()
                var renewed = false
                while (true) {
                    val next = _state.value.queue.firstOrNull() ?: break
                    try {
                        fetchWithRetry(next)
                    } catch (e: TilesException) {
                        // A release keeps only its newest files, so an older list leads nowhere: ask for the list again.
                        if (!e.gone || renewed || !renewQueue()) throw e
                        renewed = true
                        continue
                    }
                    val here = withContext(Dispatchers.IO) { store.files() }
                    _state.update { it.copy(files = here, queue = it.queue.filter { f -> f.file != next.file }, current = 0) }
                    if (next is MapPart) finishMaps()
                }
            } catch (e: TilesException) {
                _state.update { it.copy(error = e.error, queue = emptyList(), current = 0) }
            }
        }
    }

    /** New lists, and in the queue the files that took the place of the old ones. */
    private suspend fun renewQueue(): Boolean {
        val maps = runCatching { store.fetchMaps() }
        val buildings = runCatching { store.fetchBuildings() }
        if (maps.isFailure && buildings.isFailure) return false
        _state.update { old ->
            val s = old.copy(maps = maps.getOrDefault(old.maps), buildings = buildings.getOrDefault(old.buildings), current = 0)
            val wanted = s.queue.flatMap { f ->
                TileStore.mapOf(f.file)?.let { id -> s.maps.firstOrNull { it.id == id }?.parts.orEmpty() }
                    ?: listOfNotNull(TileStore.square(f.file)?.let { (_, key) -> s.squaresOnline[key] })
            }
            s.copy(queue = s.missing(wanted.distinctBy { it.file }))
        }
        return true
    }

    private suspend fun finishMaps() {
        val s = _state.value
        val ready = s.maps.filter { m -> s.isComplete(m.parts) && s.installedMaps.none { it.id == m.id && it.version == m.version } }
        if (ready.isEmpty()) return
        val (maps, files) = withContext(Dispatchers.IO) {
            ready.forEach(store::install)
            store.installedMaps() to store.files()
        }
        _state.update { it.copy(installedMaps = maps, files = files) }
        onMapInstalled()
    }

    private suspend fun fetchWithRetry(f: TileFile) {
        var failures = 0
        var best = -1L
        while (true) {
            var shown = -STEP
            try {
                return store.fetch(f) { have ->
                    if (have > best) {
                        best = have
                        failures = 0
                    }
                    if (have - shown >= STEP) {
                        shown = have
                        _state.update { it.copy(current = have) }
                    }
                }
            } catch (e: TilesException) {
                if (e.error == TilesError.CHECKSUM) best = f.size // starting over is no progress
                if (++failures >= TRIES || e.error == TilesError.NO_SPACE || e.gone) throw e
                delay(minOf(MAX_WAIT_MS, RETRY_MS shl failures))
            }
        }
    }

    /** Stops; what is complete stays, and the file in progress carries on from there next time. */
    fun stop() {
        job?.cancel()
        job = null
        _state.update { it.copy(queue = emptyList(), current = 0) }
    }

    fun removeMap(id: String) = remove { store.removeMap(id) }

    fun removeBuildings() = remove { store.removeBuildings() }

    private fun remove(what: () -> Unit) {
        stop()
        what()
        _state.update { it.copy(installedMaps = store.installedMaps(), files = store.files(), error = null) }
    }

    private companion object {
        const val DAY_MS = 24 * 3600 * 1000L
        const val MOST_FAILURES = 20
        const val MOST_ASK_MS = 300_000L
        const val TRIES = 8
        const val RETRY_MS = 500L
        const val MAX_WAIT_MS = 30_000L
        const val STEP = 1024 * 1024L
    }
}
