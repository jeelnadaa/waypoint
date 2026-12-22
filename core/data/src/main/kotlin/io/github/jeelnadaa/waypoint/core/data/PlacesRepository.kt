package io.github.jeelnadaa.waypoint.core.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.SavedPlace
import io.github.jeelnadaa.waypoint.core.model.SavedPlaceKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

@Serializable
data class PlacesState(
    val saved: List<SavedPlace> = emptyList(),
    val recents: List<Place> = emptyList(),
)

object PlacesStateSerializer : Serializer<PlacesState> {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    override val defaultValue = PlacesState()
    override suspend fun readFrom(input: InputStream): PlacesState = try {
        json.decodeFromString(PlacesState.serializer(), input.readBytes().decodeToString())
    } catch (e: SerializationException) {
        throw CorruptionException("Unreadable places file", e)
    }

    override suspend fun writeTo(t: PlacesState, output: OutputStream) {
        output.write(json.encodeToString(PlacesState.serializer(), t).encodeToByteArray())
    }
}

/** Saved places and recent searches. Stored on the device only; works offline. */
class PlacesRepository(private val store: DataStore<PlacesState>, private val clock: () -> Long = System::currentTimeMillis) {
    val saved: Flow<List<SavedPlace>> = store.data.map { s ->
        s.saved.sortedWith(compareBy<SavedPlace> { it.kind.ordinal }.thenBy { it.name.lowercase() })
    }
    val recents: Flow<List<Place>> = store.data.map { it.recents }

    /** Saves a place. HOME and WORK are unique: saving a new one replaces the old one. */
    suspend fun save(name: String, place: Place, kind: SavedPlaceKind = SavedPlaceKind.CUSTOM): SavedPlace {
        val entry = SavedPlace(
            id = UUID.randomUUID().toString(),
            name = name.trim().ifEmpty { place.name },
            point = place.point,
            kind = kind,
            address = place.subtitle,
            createdAt = clock(),
        )
        store.updateData { s ->
            val kept = if (kind == SavedPlaceKind.CUSTOM) s.saved else s.saved.filterNot { it.kind == kind }
            s.copy(saved = kept + entry)
        }
        return entry
    }

    /** Places out of a backup; what is here already stays as it is. Returns how many came in. */
    suspend fun addAll(incoming: List<SavedPlace>): Int {
        var added = 0
        store.updateData { s ->
            val news = PlacesBackup.news(s.saved, incoming).map { it.copy(id = UUID.randomUUID().toString(), createdAt = if (it.createdAt > 0) it.createdAt else clock()) }
            added = news.size
            s.copy(saved = s.saved + news)
        }
        return added
    }

    suspend fun rename(id: String, name: String) = store.updateData { s ->
        s.copy(saved = s.saved.map { if (it.id == id && name.isNotBlank()) it.copy(name = name.trim()) else it })
    }

    suspend fun delete(id: String) = store.updateData { s -> s.copy(saved = s.saved.filterNot { it.id == id }) }

    suspend fun deleteKind(kind: SavedPlaceKind) = store.updateData { s -> if (s.saved.any { it.kind == kind }) s.copy(saved = s.saved.filterNot { it.kind == kind }) else s }

    suspend fun addRecent(place: Place) = store.updateData { s ->
        s.copy(recents = (listOf(place) + s.recents.filterNot { it.id == place.id }).take(MAX_RECENTS))
    }

    suspend fun clearRecents() = store.updateData { it.copy(recents = emptyList()) }

    /** Offline search over saved places and recents. */
    fun searchLocal(state: PlacesState, query: String): List<Place> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val fromSaved = state.saved.filter { q in it.name.lowercase() || q in it.address.lowercase() }
            .map { Place(id = "saved:${it.id}", name = it.name, point = it.point, subtitle = it.address) }
        val fromRecents = state.recents.filter { q in it.name.lowercase() || q in it.subtitle.lowercase() }
        return (fromSaved + fromRecents).distinctBy { it.id }
    }

    val state: Flow<PlacesState> = store.data

    companion object {
        const val MAX_RECENTS = 12
    }
}
