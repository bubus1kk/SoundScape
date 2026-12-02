package com.soundscape.app.playback

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.soundscape.app.core.data.offline.DeletedAccountPlayback
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Bridges account deletion to the app-owned playback files. */
@OptIn(UnstableApi::class)
internal class AccountPlaybackFiles @Inject constructor(
    private val cache: PlaybackAudioCache,
    private val store: PlaybackStore,
) : DeletedAccountPlayback {
    override suspend fun purge(account: UUID) {
        withContext(Dispatchers.IO) { store.purge(account) }
        cache.purgeAccount(account)
    }
}
