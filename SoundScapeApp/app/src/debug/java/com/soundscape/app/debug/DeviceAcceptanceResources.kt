package com.soundscape.app.debug

import com.soundscape.app.core.domain.repository.DiscoverySettings
import com.soundscape.app.core.domain.repository.PlaceCards
import com.soundscape.app.core.network.MapContentApi
import com.soundscape.app.device.AndroidGeofences
import com.soundscape.app.device.DeviceMotion
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Exposes device and map adapters to opt-in tests in a fixture APK. */
@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface DeviceAcceptanceResources {
    fun settings(): DiscoverySettings
    fun monitor(): AndroidGeofences
    fun motion(): DeviceMotion
    /** Returns the same place card port used by map navigation. */
    fun cards(): PlaceCards

    /** Exposes the two HTTP reads used to assemble a published city card. */
    fun mapContent(): MapContentApi
}
