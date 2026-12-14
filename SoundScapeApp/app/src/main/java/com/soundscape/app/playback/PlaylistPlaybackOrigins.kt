package com.soundscape.app.playback

import com.soundscape.app.core.domain.model.QueueEntry
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class PlaylistPlaybackOrigin(
    val id: UUID,
    val title: String,
    private val entries: Set<UUID>,
    private val identity: UUID?,
) {
    fun forOccurrence(occurrence: UUID?, currentIdentity: UUID?): PlaylistPlaybackOrigin? =
        takeIf { identity == currentIdentity && occurrence in entries }
}

/** Source of the current in-process playlist queue, shared by the library and playlist viewer. */
@Singleton
internal class PlaylistPlaybackOrigins @Inject constructor() {
    private val current = MutableStateFlow<PlaylistPlaybackOrigin?>(null)
    val source = current.asStateFlow()

    fun record(id: UUID, title: String, entries: List<QueueEntry>, identity: UUID?) {
        current.value = PlaylistPlaybackOrigin(id, title, entries.map(QueueEntry::id).toSet(), identity)
    }
}
