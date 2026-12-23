package io.github.jeelnadaa.waypoint.update

import io.github.jeelnadaa.waypoint.AppGraph
import io.github.jeelnadaa.waypoint.ui.DataUpdates
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

/** Brings everything downloaded up to date without being asked (SPEC.md §4.2): only what is on the phone, never during a trip. */
class DataUpdater(
    private val graph: AppGraph,
    private val freeBytes: () -> Long,
    /** Whether what is running may go on when this is stopped: somebody looks after it, and it costs nothing. */
    private val mayGoOn: () -> Boolean = { false },
) {
    /** [done]: maps, buildings, roads and places that are new now. [again]: something is left that may work out later. */
    data class Result(val done: DataUpdates = DataUpdates(), val again: Boolean = false)

    suspend fun run(): Result {
        if (!graph.settings.settings.first().autoDownloadUpdates) return Result()
        if (graph.navigation.state.value != null) return Result(again = true)
        return coroutineScope {
            val work = async { update() }
            val trip = launch {
                graph.navigation.state.first { it != null }
                work.cancel()
            }
            try {
                work.await()
            } catch (_: CancellationException) {
                ensureActive() // stopped from outside, not by a trip
                Result(again = true)
            } finally {
                trip.cancel()
            }
        }
    }

    private suspend fun update(): Result {
        graph.packs.updateInstalled()
        graph.tiles.refresh(now = true)
        listOf(graph.routingAreas.refresh(), graph.searchAreas.refresh()).joinAll()
        graph.tiles.state.first { !it.loading }
        val done = mutableListOf<DataUpdates.Item>()
        // Smallest first: places and roads are used most, and room may run out.
        for (item in outdated().filter { it.progress == null }.sortedBy { it.size }) {
            if (freeBytes() - room(item) < RESERVE) continue
            install(item)
            if (outdated().none { it.kind == item.kind && it.id == item.id }) done += item
        }
        val unreachable = graph.routingAreas.state.value.catalogError != null || graph.searchAreas.state.value.catalogError != null || graph.tiles.state.value.error != null
        return Result(DataUpdates(done), again = unreachable || outdated().any { it.failed })
    }

    private fun outdated() = DataUpdates.of(graph.tiles.state.value, graph.routingAreas.state.value, graph.searchAreas.state.value, graph.packs.state.value).maps.items

    /** Room needed while the old version is still there. */
    private fun room(item: DataUpdates.Item): Long = item.size + when (item.kind) {
        DataUpdates.Kind.ROADS -> graph.routingAreas.state.value.entries.first { it.area.id == item.id }.area.tarSize
        DataUpdates.Kind.PLACES -> graph.searchAreas.state.value.entries.first { it.area.id == item.id }.area.size
        else -> 0
    }

    private suspend fun install(item: DataUpdates.Item) = when (item.kind) {
        DataUpdates.Kind.ROADS -> graph.routingAreas.run { follow(install(state.value.entries.first { it.area.id == item.id }.area)) { stop(item.id) } }
        DataUpdates.Kind.PLACES -> graph.searchAreas.run { follow(install(state.value.entries.first { it.area.id == item.id }.area)) { stop(item.id) } }
        DataUpdates.Kind.PACK -> Unit
        DataUpdates.Kind.MAP, DataUpdates.Kind.BUILDINGS -> graph.tiles.run {
            val s = state.value
            val files = if (item.kind == DataUpdates.Kind.MAP) s.maps.first { it.id == item.id }.parts else s.buildings.first { it.id == item.id }.cells
            download(s.updatesOf(files))
            orStop({ stop() }) { state.first { it.queue.isEmpty() } }
            Unit
        }
    }

    private suspend fun follow(job: Job, stop: () -> Unit) = orStop(stop) { job.join() }

    /** Downloads belong to the app, not to this job. Without Wi-Fi, or with a trip on, they must end with it. */
    private suspend fun <T> orStop(stop: () -> Unit, wait: suspend () -> T): T = try {
        wait()
    } catch (e: CancellationException) {
        if (graph.navigation.state.value != null || !mayGoOn()) stop()
        throw e
    }

    companion object {
        /** An update never takes the phone's last free space. */
        const val RESERVE = 1_000_000_000L
    }
}
