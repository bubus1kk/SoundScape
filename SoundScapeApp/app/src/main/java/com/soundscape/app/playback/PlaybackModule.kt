package com.soundscape.app.playback

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.soundscape.app.core.data.offline.DeletedAccountPlayback
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.core.domain.repository.AudioCache
import com.soundscape.app.core.domain.repository.AudioDownloads
import com.soundscape.app.core.domain.repository.PlaybackController
import com.soundscape.app.core.domain.repository.ListeningHistory
import com.soundscape.app.core.domain.repository.PlaybackQueueControls
import com.soundscape.app.core.domain.repository.PlaybackSourceResolver
import com.soundscape.app.core.domain.repository.PlaybackStarter
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.network.ConnectivityChecker
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.UUID
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@Module
@InstallIn(SingletonComponent::class)
@OptIn(UnstableApi::class)
internal abstract class PlaybackModule {
    @Binds abstract fun controller(implementation: PlaybackCoordinator): PlaybackController
    @Binds abstract fun starter(implementation: PlaybackCoordinator): PlaybackStarter
    @Binds abstract fun controls(implementation: PlaybackCoordinator): PlaybackQueueControls
    @Binds abstract fun audioCache(implementation: PlaybackAudioCache): AudioCache
    @Binds abstract fun downloads(implementation: MediaStoreAudioDownloads): AudioDownloads
    @Binds abstract fun deletedAccountPlayback(implementation: AccountPlaybackFiles): DeletedAccountPlayback

    companion object {
        @Provides
        @Singleton
        fun coordinator(
            resolver: PlaybackSourceResolver,
            profile: ProfileSession,
            store: PlaybackStore,
            connection: PlaybackConnection,
            history: ListeningHistory,
            cache: PlaybackAudioCache,
            connectivity: ConnectivityChecker,
        ): PlaybackCoordinator {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            val sources = object : PlaybackSourceResolver {
                override suspend fun resolve(trackId: UUID): DomainResult<PlaybackSource> {
                    val owner = profile.accountId.value
                    if (connectivity.isOffline()) {
                        return cache.offlineSource(trackId, owner)?.let { DomainResult.Success(it) }
                            ?: DomainResult.Failure(DomainError.Network)
                    }
                    return resolver.resolve(trackId).also {
                        if (it is DomainResult.Success) cache.reviewSource(it.value, owner)
                    }
                }
            }
            return PlaybackCoordinator(sources, profile, store, connection::connect, scope, Dispatchers.IO)
                .also { playback ->
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        playback.historyStarts.collect { start -> history.record(start.scope, start.event) }
                    }
                }
        }
    }
}

/** Allows process entry points to retrieve the production audio resources. */
@EntryPoint
@InstallIn(SingletonComponent::class)
@OptIn(UnstableApi::class)
internal interface PlaybackResources {
    fun audioCache(): PlaybackAudioCache
    fun audioDownloads(): MediaStoreAudioDownloads
    fun history(): ListeningHistory
}
