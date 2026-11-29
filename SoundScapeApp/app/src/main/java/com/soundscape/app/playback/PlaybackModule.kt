package com.soundscape.app.playback

import com.soundscape.app.core.domain.repository.PlaybackController
import com.soundscape.app.core.domain.repository.PlaybackQueueControls
import com.soundscape.app.core.domain.repository.PlaybackSourceResolver
import com.soundscape.app.core.domain.repository.PlaybackStarter
import com.soundscape.app.core.domain.repository.ProfileSession
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

@Module
@InstallIn(SingletonComponent::class)
internal abstract class PlaybackModule {
    @Binds abstract fun controller(implementation: PlaybackCoordinator): PlaybackController
    @Binds abstract fun starter(implementation: PlaybackCoordinator): PlaybackStarter
    @Binds abstract fun controls(implementation: PlaybackCoordinator): PlaybackQueueControls

    companion object {
        @Provides
        @Singleton
        fun coordinator(
            resolver: PlaybackSourceResolver,
            profile: ProfileSession,
            store: PlaybackStore,
            connection: PlaybackConnection,
        ): PlaybackCoordinator = PlaybackCoordinator(resolver, profile, store, connection::connect,
            CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), Dispatchers.IO)
    }
}
