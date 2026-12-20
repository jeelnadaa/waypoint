package io.github.jeelnadaa.waypoint.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import java.io.File

/** One instance of each store per process. */
object Stores {
    @Volatile private var settings: DataStore<Preferences>? = null
    @Volatile private var places: DataStore<PlacesState>? = null

    /** Tests replace the file-backed stores with in-memory ones before anything reads them. */
    fun overrideForTests(settings: DataStore<Preferences>, places: DataStore<PlacesState>) {
        this.settings = settings
        this.places = places
    }

    fun settings(context: Context): DataStore<Preferences> = settings ?: synchronized(this) {
        settings ?: PreferenceDataStoreFactory.create {
            File(context.applicationContext.filesDir, "datastore/settings.preferences_pb")
        }.also { settings = it }
    }

    fun places(context: Context): DataStore<PlacesState> = places ?: synchronized(this) {
        places ?: DataStoreFactory.create(PlacesStateSerializer) {
            File(context.applicationContext.filesDir, "datastore/places.json")
        }.also { places = it }
    }
}
