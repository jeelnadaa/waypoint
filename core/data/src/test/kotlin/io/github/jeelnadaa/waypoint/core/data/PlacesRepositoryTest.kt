package io.github.jeelnadaa.waypoint.core.data

import androidx.datastore.core.DataStoreFactory
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.emptyPreferences
import org.junit.Assume
import com.google.common.truth.Truth.assertThat
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.SavedPlaceKind
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PlacesRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun place(id: String, name: String, sub: String = "") = Place(id, name, GeoPoint(1.0, 2.0), sub)

    @Test fun saveRenameDeleteAndUniqueHome() = runTest(UnconfinedTestDispatcher()) {
        val store = MemoryDataStore(PlacesState())
        val repo = PlacesRepository(store) { 1000L }
        val home1 = repo.save("", place("a", "12 Elm Row"), SavedPlaceKind.HOME)
        repo.save("Gym", place("b", "Iron Works"))
        val home2 = repo.save("New home", place("c", "5 River Ct"), SavedPlaceKind.HOME)

        var saved = repo.saved.first()
        assertThat(saved.map { it.name }).containsExactly("New home", "Gym").inOrder()
        assertThat(saved.none { it.id == home1.id }).isTrue()
        assertThat(home1.name).isEqualTo("12 Elm Row") // blank name falls back to the place name

        repo.rename(saved[1].id, "  Mom's house ")
        repo.delete(home2.id)
        saved = repo.saved.first()
        assertThat(saved.map { it.name }).containsExactly("Mom's house")
    }

    @Test fun recentsAreDedupedAndCapped() = runTest(UnconfinedTestDispatcher()) {
        val store = MemoryDataStore(PlacesState())
        val repo = PlacesRepository(store)
        repeat(15) { repo.addRecent(place("id$it", "Place $it")) }
        repo.addRecent(place("id3", "Place 3"))
        val recents = repo.recents.first()
        assertThat(recents).hasSize(PlacesRepository.MAX_RECENTS)
        assertThat(recents.first().id).isEqualTo("id3")
        assertThat(recents.count { it.id == "id3" }).isEqualTo(1)
    }

    @Test fun offlineSearchFindsSavedAndRecents() = runTest(UnconfinedTestDispatcher()) {
        val store = MemoryDataStore(PlacesState())
        val repo = PlacesRepository(store)
        repo.save("Blackline Coffee", place("x", "Blackline", "214 Harbor Ave"))
        repo.addRecent(place("r1", "Harbor Roasters", "Mission St"))
        val hits = repo.searchLocal(repo.state.first(), "harbor")
        assertThat(hits.map { it.name }).containsExactly("Blackline Coffee", "Harbor Roasters").inOrder()
        assertThat(repo.searchLocal(repo.state.first(), " ")).isEmpty()
    }

    @Test fun settingsDefaultsAndUpdates() = runTest(UnconfinedTestDispatcher()) {
        val store = MemoryDataStore(emptyPreferences())
        val repo = SettingsRepository(store)
        val d = repo.settings.first()
        assertThat(d.themeId).isNull()
        assertThat(d.units).isEqualTo(Units.METRIC)
        assertThat(d.voiceFollowsTheme).isTrue()
        repo.setTheme("frontier")
        repo.setUnits(Units.IMPERIAL)
        repo.setTravelMode(TravelMode.BIKE)
        repo.saveCamera(CameraSnapshot(GeoPoint(37.0, -122.0), 15.5))
        val s = repo.settings.first()
        assertThat(s.themeId).isEqualTo("frontier")
        assertThat(s.units).isEqualTo(Units.IMPERIAL)
        assertThat(s.travelMode).isEqualTo(TravelMode.BIKE)
        assertThat(s.lastCamera!!.zoom).isEqualTo(15.5)
    }

    @Test fun theWorldSpeaksUntilAVoiceIsChosen() = runTest(UnconfinedTestDispatcher()) {
        // Older versions could switch "voice follows world" off without a voice to use instead.
        val left = androidx.datastore.preferences.core.preferencesOf(androidx.datastore.preferences.core.booleanPreferencesKey("voice_follows_theme") to false)
        val repo = SettingsRepository(MemoryDataStore(left))
        assertThat(repo.settings.first().voiceWith("outlaw")).isEqualTo("outlaw")
        repo.setVoice("sage")
        assertThat(repo.settings.first().voiceWith("outlaw")).isEqualTo("sage")
        repo.setVoice(Settings.PHONE_VOICE)
        assertThat(repo.settings.first().voiceWith("outlaw")).isEqualTo("phone")
        repo.setVoice(null)
        assertThat(repo.settings.first().voiceWith("outlaw")).isEqualTo("outlaw")
    }

    /** Real file-backed store round trip. Skipped on Windows, where DataStore cannot replace files in temp dirs. */
    @Test fun fileBackedStoreRoundTrip() = runTest(UnconfinedTestDispatcher()) {
        Assume.assumeFalse(System.getProperty("os.name").lowercase().contains("windows"))
        val file = tmp.root.resolve("real.json")
        val store = DataStoreFactory.create(PlacesStateSerializer, scope = backgroundScope) { file }
        val repo = PlacesRepository(store)
        repo.save("Gym", place("g", "Iron Works"))
        repo.addRecent(place("r", "Harbor"))
        assertThat(repo.saved.first().single().name).isEqualTo("Gym")
        assertThat(file.readText()).contains("Iron Works".let { "Gym" })
    }
}
