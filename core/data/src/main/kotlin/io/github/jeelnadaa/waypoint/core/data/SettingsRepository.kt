package io.github.jeelnadaa.waypoint.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.RouteOptions
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class CameraSnapshot(val center: GeoPoint, val zoom: Double)

/** Day/night map appearance (SPEC.md Phase 2b/3). */
enum class MapAppearance { AUTO, DAY, NIGHT }

data class Settings(
    /** null until the owner picked a world on first run. */
    val themeId: String?,
    val units: Units,
    /** The world speaks with its own voice; so it does until another one is chosen. */
    val voiceFollowsTheme: Boolean,
    val travelMode: TravelMode,
    val lastCamera: CameraSnapshot?,
    val autoDownloadUpdates: Boolean,
    /** Chosen voice when it does not follow the world: a pack id, or [PHONE_VOICE]. */
    val voiceId: String?,
    /** Show fog of war on the main map (the World map always shows it). */
    val fogOnMap: Boolean = false,
    /** Map style day/night variant. */
    val mapAppearance: MapAppearance = MapAppearance.AUTO,
    /** Theme-matched live traffic flow overlay (requires a TomTom API key). */
    val trafficEnabled: Boolean = true,
    /** Optional user-supplied TomTom API key stored locally (never committed). */
    val trafficApiKey: String = "",
    /** Tolls, highways and ferries the driver wants to avoid. */
    val routeOptions: RouteOptions = RouteOptions(),
    /** Photo map instead of the world's drawing (needs the TomTom key). */
    val satellite: Boolean = false,
    /** A trip goes on in a small window over other apps. */
    val floatingTrip: Boolean = true,
    /** Updates of downloaded data the driver said "later" to; newer ones are shown again. */
    val updatesLater: String = "",
    /** The owner does not want help from Wi-Fi and mobile masts for the position. */
    val gpsAlone: Boolean = false,
    /** What the owner's trips have taught about travel times; stays on the phone. */
    val ownPace: String = "",
) {
    /** The voice asked for: a pack id or [PHONE_VOICE]; [worldsOwn] is the one of the world in use. */
    fun voiceWith(worldsOwn: String?): String? = if (voiceFollowsTheme) worldsOwn else voiceId

    companion object {
        const val PHONE_VOICE = "phone"
    }
}

class SettingsRepository(private val store: DataStore<Preferences>) {
    val settings: Flow<Settings> = store.data.map { p ->
        val lat = p[LAST_LAT]
        val lon = p[LAST_LON]
        Settings(
            themeId = p[THEME],
            units = p[UNITS]?.let { runCatching { Units.valueOf(it) }.getOrNull() } ?: Units.METRIC,
            voiceFollowsTheme = (p[VOICE_FOLLOWS] ?: true) || p[VOICE_ID] == null,
            travelMode = p[MODE]?.let { runCatching { TravelMode.valueOf(it) }.getOrNull() } ?: TravelMode.DRIVE,
            lastCamera = if (lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0) {
                CameraSnapshot(GeoPoint(lat, lon), p[LAST_ZOOM] ?: 14.0)
            } else null,
            autoDownloadUpdates = p[AUTO_UPDATES] ?: true,
            voiceId = p[VOICE_ID],
            fogOnMap = p[FOG_ON_MAP] ?: false,
            mapAppearance = p[MAP_APPEARANCE]?.let { runCatching { MapAppearance.valueOf(it) }.getOrNull() } ?: MapAppearance.AUTO,
            trafficEnabled = p[TRAFFIC_ENABLED] ?: true,
            trafficApiKey = p[TRAFFIC_API_KEY].orEmpty(),
            routeOptions = RouteOptions(p[AVOID_TOLLS] ?: false, p[AVOID_HIGHWAYS] ?: false, p[AVOID_FERRIES] ?: false),
            satellite = p[SATELLITE] ?: false,
            floatingTrip = p[FLOATING_TRIP] ?: true,
            updatesLater = p[UPDATES_LATER].orEmpty(),
            gpsAlone = p[GPS_ALONE] ?: false,
            ownPace = p[OWN_PACE].orEmpty(),
        )
    }

    suspend fun setTheme(id: String) = store.edit { it[THEME] = id }
    suspend fun setUnits(units: Units) = store.edit { it[UNITS] = units.name }
    suspend fun setTravelMode(mode: TravelMode) = store.edit { it[MODE] = mode.name }
    suspend fun setAutoDownloadUpdates(on: Boolean) = store.edit { it[AUTO_UPDATES] = on }
    /** A voice pack, [Settings.PHONE_VOICE], or null for the world's own. */
    suspend fun setVoice(id: String?) = store.edit {
        it[VOICE_FOLLOWS] = id == null
        if (id != null) it[VOICE_ID] = id
    }
    suspend fun setFogOnMap(on: Boolean) = store.edit { it[FOG_ON_MAP] = on }
    suspend fun setMapAppearance(appearance: MapAppearance) = store.edit { it[MAP_APPEARANCE] = appearance.name }
    suspend fun setTrafficEnabled(on: Boolean) = store.edit { it[TRAFFIC_ENABLED] = on }
    suspend fun setTrafficApiKey(key: String) = store.edit { it[TRAFFIC_API_KEY] = key.trim() }
    suspend fun setRouteOptions(o: RouteOptions) = store.edit {
        it[AVOID_TOLLS] = o.avoidTolls
        it[AVOID_HIGHWAYS] = o.avoidHighways
        it[AVOID_FERRIES] = o.avoidFerries
    }
    suspend fun setFloatingTrip(on: Boolean) = store.edit { it[FLOATING_TRIP] = on }
    suspend fun setUpdatesLater(key: String) = store.edit { it[UPDATES_LATER] = key }
    suspend fun setGpsAlone(on: Boolean) = store.edit { it[GPS_ALONE] = on }
    suspend fun setOwnPace(learned: String) = store.edit { it[OWN_PACE] = learned }
    suspend fun setSatellite(on: Boolean) = store.edit { it[SATELLITE] = on }
    suspend fun saveCamera(c: CameraSnapshot) = store.edit {
        it[LAST_LAT] = c.center.lat
        it[LAST_LON] = c.center.lon
        it[LAST_ZOOM] = c.zoom
    }

    private companion object {
        val THEME = stringPreferencesKey("theme_id")
        val UNITS = stringPreferencesKey("units")
        val VOICE_FOLLOWS = booleanPreferencesKey("voice_follows_theme")
        val MODE = stringPreferencesKey("travel_mode")
        val AUTO_UPDATES = booleanPreferencesKey("auto_download_updates")
        val VOICE_ID = stringPreferencesKey("voice_id")
        val FOG_ON_MAP = booleanPreferencesKey("fog_on_map")
        val MAP_APPEARANCE = stringPreferencesKey("map_appearance")
        val TRAFFIC_ENABLED = booleanPreferencesKey("traffic_enabled")
        val TRAFFIC_API_KEY = stringPreferencesKey("traffic_api_key")
        val AVOID_TOLLS = booleanPreferencesKey("avoid_tolls")
        val AVOID_HIGHWAYS = booleanPreferencesKey("avoid_highways")
        val AVOID_FERRIES = booleanPreferencesKey("avoid_ferries")
        val FLOATING_TRIP = booleanPreferencesKey("floating_trip")
        val UPDATES_LATER = stringPreferencesKey("updates_later")
        val GPS_ALONE = booleanPreferencesKey("gps_alone")
        val OWN_PACE = stringPreferencesKey("own_pace")
        val SATELLITE = booleanPreferencesKey("satellite")
        val LAST_LAT = doublePreferencesKey("last_lat")
        val LAST_LON = doublePreferencesKey("last_lon")
        val LAST_ZOOM = doublePreferencesKey("last_zoom")
    }
}
