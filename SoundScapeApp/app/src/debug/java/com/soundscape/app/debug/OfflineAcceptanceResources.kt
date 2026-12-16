package com.soundscape.app.debug

import com.soundscape.app.core.domain.repository.PlaybackController
import com.soundscape.app.core.domain.repository.PlaylistLibrary
import com.soundscape.app.core.domain.repository.TrackMetadataCache
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface OfflineAcceptanceResources {
    fun playback(): PlaybackController
    fun trackMetadata(): TrackMetadataCache

    fun playlists(): PlaylistLibrary
}
