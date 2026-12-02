package com.soundscape.app.core.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.soundscape.app.core.domain.model.AudioCacheLimit
import javax.inject.Inject
import kotlinx.coroutines.flow.map

private val cacheLimit = stringPreferencesKey("audio_cache_limit")

/** Stores the device audio cache budget alongside its existing local preferences. */
class AudioStoragePreferences @Inject constructor(private val store: DataStore<Preferences>) {
    /** The selected budget, with 500 MB as the default. */
    val limits = store.data.map { prefs ->
        AudioCacheLimit.entries.firstOrNull { it.name == prefs[cacheLimit] } ?: AudioCacheLimit.MB_500
    }

    /** Persists an explicitly selected budget. */
    suspend fun save(limit: AudioCacheLimit) { store.edit { it[cacheLimit] = limit.name } }
}
