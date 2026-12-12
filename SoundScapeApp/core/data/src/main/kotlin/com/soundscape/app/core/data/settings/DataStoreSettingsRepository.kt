package com.soundscape.app.core.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.soundscape.app.core.domain.model.DiscoveryPreferences
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeofenceRadius
import com.soundscape.app.core.domain.model.ThemeMode
import com.soundscape.app.core.domain.model.ThemePreset
import com.soundscape.app.core.domain.model.UserSettings
import com.soundscape.app.core.domain.repository.SettingsRepository
import com.soundscape.app.core.domain.repository.DiscoverySettings
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

/** Persists appearance and device preferences in the existing application DataStore. */
@Singleton
class DataStoreSettingsRepository @Inject constructor(
    private val store: DataStore<Preferences>,
) : SettingsRepository, DiscoverySettings {
    override val preferences = store.data.map { saved ->
        val defaults = DiscoveryPreferences()
        DiscoveryPreferences(
            geofencingEnabled = saved[GEOFENCING] ?: defaults.geofencingEnabled,
            geofenceRadius = GeofenceRadius.entries.firstOrNull { it.name == saved[RADIUS] }
                ?: defaults.geofenceRadius,
            shakeEnabled = saved[SHAKE] ?: defaults.shakeEnabled,
            hapticsEnabled = saved[HAPTICS] ?: defaults.hapticsEnabled,
        )
    }.catch { failure ->
        if (failure is IOException) emit(DiscoveryPreferences()) else throw failure
    }

    /** Updates all device preferences in one transaction. */
    override suspend fun update(preferences: DiscoveryPreferences): DomainResult<Unit> = try {
        store.edit {
            it[GEOFENCING] = preferences.geofencingEnabled
            it[RADIUS] = preferences.geofenceRadius.name
            it[SHAKE] = preferences.shakeEnabled
            it[HAPTICS] = preferences.hapticsEnabled
        }
        DomainResult.Success(Unit)
    } catch (_: IOException) {
        DomainResult.Failure(DomainError.Unexpected)
    }

    override suspend fun setHapticsEnabled(enabled: Boolean): DomainResult<Boolean> = try {
        var changed = false
        store.edit {
            val previous = it[HAPTICS] ?: DiscoveryPreferences().hapticsEnabled
            changed = previous != enabled
            if (changed) it[HAPTICS] = enabled
        }
        DomainResult.Success(changed)
    } catch (_: IOException) {
        DomainResult.Failure(DomainError.Unexpected)
    }

    override val settings = store.data.map { preferences ->
        UserSettings(
            mode = ThemeMode.entries.firstOrNull { it.name == preferences[MODE] } ?: ThemeMode.SYSTEM,
            preset = ThemePreset.entries.firstOrNull { it.name == preferences[PRESET] } ?: ThemePreset.ATLAS,
            dynamicColor = preferences[DYNAMIC] ?: false,
        )
    }

    override suspend fun setMode(mode: ThemeMode) { store.edit { it[MODE] = mode.name } }
    override suspend fun setPreset(preset: ThemePreset) { store.edit { it[PRESET] = preset.name } }
    override suspend fun setDynamicColor(enabled: Boolean) { store.edit { it[DYNAMIC] = enabled } }

    private companion object {
        val GEOFENCING = booleanPreferencesKey("discovery_geofencing")
        val RADIUS = stringPreferencesKey("discovery_radius")
        val SHAKE = booleanPreferencesKey("discovery_shake")
        val HAPTICS = booleanPreferencesKey("discovery_haptics")
        val MODE = stringPreferencesKey("theme_mode")
        val PRESET = stringPreferencesKey("theme_preset")
        val DYNAMIC = booleanPreferencesKey("dynamic_color")
    }
}
