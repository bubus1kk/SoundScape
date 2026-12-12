package com.soundscape.app.device

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.repository.DiscoveryDeviceAccess
import com.soundscape.app.core.domain.repository.GeofenceEntries
import com.soundscape.app.core.domain.repository.GeofenceMonitor
import com.soundscape.app.core.domain.repository.LocationProvider
import com.soundscape.app.core.domain.repository.MusicPlaceRepository
import com.soundscape.app.core.domain.repository.MusicPins
import com.soundscape.app.core.domain.repository.RandomSource
import com.soundscape.app.core.domain.repository.ShakeGestureSource
import com.soundscape.app.core.domain.usecase.DiscoverRandomPlaceTrackUseCase
import com.soundscape.app.core.domain.usecase.GetNearbyPlacesUseCase
import com.soundscape.app.core.domain.usecase.GetPublicMusicPinUseCase
import com.soundscape.app.core.domain.usecase.ShakeDiscoveryUseCase
import com.soundscape.app.core.domain.usecase.UpdateGeofencesUseCase
import com.soundscape.app.presentation.haptics.HapticFeedbackController
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlin.random.Random

/** Connects the Android adapters to existing Domain ports. */
@Module
@InstallIn(SingletonComponent::class)
internal abstract class DeviceModule {
    @Binds abstract fun location(adapter: FusedDeviceLocation): LocationProvider
    @Binds abstract fun motion(adapter: DeviceMotion): ShakeGestureSource
    @Binds abstract fun deviceAccess(adapter: DeviceMotion): DiscoveryDeviceAccess
    @Binds abstract fun monitor(adapter: AndroidGeofences): GeofenceMonitor
    @Binds abstract fun entries(adapter: AndroidGeofences): GeofenceEntries
    @Binds abstract fun haptics(adapter: AndroidHaptics): HapticFeedbackController

    companion object {
        @Provides
        fun random(): RandomSource = object : RandomSource {
            override fun nextIndex(upperBoundExclusive: Int): DomainResult<Int> =
                if (upperBoundExclusive > 0) DomainResult.Success(Random.nextInt(upperBoundExclusive))
                else DomainResult.Failure(DomainError.NoCandidates)
        }

        @Provides
        fun nearby(location: LocationProvider, places: MusicPlaceRepository) = GetNearbyPlacesUseCase(location, places)

        @Provides
        fun shake(places: MusicPlaceRepository, random: RandomSource) =
            ShakeDiscoveryUseCase(DiscoverRandomPlaceTrackUseCase(places, random))

        @Provides
        fun publicMusicPin(pins: MusicPins, places: MusicPlaceRepository) = GetPublicMusicPinUseCase(pins, places)

        @Provides
        fun updateGeofences(monitor: GeofenceMonitor) = UpdateGeofencesUseCase(monitor)
    }
}
