package com.soundscape.app.core.domain.repository

import com.soundscape.app.core.domain.model.DeviceAccess
import com.soundscape.app.core.domain.model.DiscoveryPreferences
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MusicGeofence
import java.util.UUID
import kotlinx.coroutines.flow.Flow

interface DiscoveryDeviceAccess {
    val locationAccess: Flow<DeviceAccess>
    val shakeAccess: Flow<DeviceAccess>
}

interface DiscoverySettings {
    suspend fun setHapticsEnabled(enabled: Boolean): DomainResult<Boolean>
    val preferences: Flow<DiscoveryPreferences>

    suspend fun update(preferences: DiscoveryPreferences): DomainResult<Unit>
}

fun interface GeofenceMonitor {
    suspend fun replace(regions: List<MusicGeofence>): DomainResult<Unit>
}

interface GeofenceEntries {
    val enteredPlaceIds: Flow<UUID>
}
