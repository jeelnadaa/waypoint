package io.github.jeelnadaa.waypoint.game

import io.github.jeelnadaa.waypoint.feature.game.ExploredCells
import io.github.jeelnadaa.waypoint.feature.game.Progress
import io.github.jeelnadaa.waypoint.feature.game.ProgressStore
import io.github.jeelnadaa.waypoint.feature.game.Rules
import io.github.jeelnadaa.waypoint.feature.game.TripResult
import io.github.jeelnadaa.waypoint.feature.game.TripTracker
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** The game layer's storage (SPEC.md Phase 2b): explored cells + progress, all on the phone. */
class GameRecorder(private val dir: File?, private val io: CoroutineDispatcher = Dispatchers.IO) {
    private val lock = Mutex()
    private var loaded = false
    lateinit var cells: ExploredCells
        private set
    private val store = ProgressStore(dir?.let { File(it, "progress.json") })
    private val _progress = MutableStateFlow(Progress())
    val progress: StateFlow<Progress> = _progress

    /** Loads cells and totals once, off the main thread. */
    suspend fun init() = lock.withLock {
        if (loaded) return@withLock
        withContext(io) {
            cells = ExploredCells(dir?.let { File(it, "cells.bin") })
            _progress.value = store.load()
        }
        loaded = true
    }

    fun startTrip(nowMs: Long): TripTracker = TripTracker(cells, nowMs)

    /** Applies the trip to the totals, saves everything and returns what was earned. */
    suspend fun finish(trip: TripTracker, arrived: Boolean, nowMs: Long): TripResult = lock.withLock {
        val result = Rules.apply(_progress.value, trip.summary(arrived, nowMs), cells.size)
        _progress.value = result.progress
        withContext(io) {
            cells.flush()
            store.save(result.progress)
        }
        result
    }

    val ready: Boolean get() = loaded
}
