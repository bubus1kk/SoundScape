package com.soundscape.app.debug

import com.soundscape.app.core.domain.repository.LocalContentDrafts
import com.soundscape.app.core.domain.repository.SyncOutbox
import com.soundscape.app.core.domain.repository.PlaybackController
import com.soundscape.app.core.domain.repository.PlaylistLibrary
import com.soundscape.app.core.domain.repository.TrackMetadataCache
import com.soundscape.app.core.network.ConnectivityChecker
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Provides the real app's draft and outbox repositories to opt-in device acceptance tests. */
@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface OfflineAcceptanceResources {
    fun drafts(): LocalContentDrafts
    fun outbox(): SyncOutbox
    fun connectivity(): ConnectivityChecker
    fun playback(): PlaybackController
    fun trackMetadata(): TrackMetadataCache

    /** Returns the same authenticated playlist library used by the workshop. */
    fun playlists(): PlaylistLibrary
}
