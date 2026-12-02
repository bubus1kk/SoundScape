package com.soundscape.app.debug

import com.soundscape.app.core.domain.repository.DiscoverySettings
import com.soundscape.app.device.AndroidGeofences
import com.soundscape.app.device.DeviceMotion
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Exposes the production monitor to opt-in tests in a fixture APK. */
@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface DeviceAcceptanceResources {
    fun settings(): DiscoverySettings
    fun monitor(): AndroidGeofences
    fun motion(): DeviceMotion
}
