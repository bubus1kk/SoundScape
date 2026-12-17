package com.soundscape.app.core.domain.repository

import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PlaybackQueue
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.core.domain.model.PlaybackState
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.model.QueueEntry
import com.soundscape.app.core.domain.model.RepeatMode
import java.util.UUID
import kotlin.time.Duration
import kotlinx.coroutines.flow.StateFlow

fun interface PlaybackStarter {
    suspend fun play(source: PlaybackSource.InApp): DomainResult<Unit>
}

interface PlaybackController : PlaybackStarter, PlaybackQueueControls {
    val state: StateFlow<PlaybackState>

    override suspend fun play(source: PlaybackSource.InApp): DomainResult<Unit> = play(source, track = null)

    suspend fun play(source: PlaybackSource.InApp, track: PlaybackTrack?): DomainResult<Unit>

    suspend fun play(tracks: List<PlaybackTrack>, startIndex: Int = 0): DomainResult<Unit>

    suspend fun playQueue(
        entries: List<QueueEntry>,
        tracks: Map<UUID, PlaybackTrack>,
        startId: UUID,
        shuffle: Boolean,
    ): DomainResult<Unit>

    suspend fun select(id: UUID): DomainResult<Unit>

    suspend fun resume(): DomainResult<Unit>

    suspend fun pause(): DomainResult<Unit>

    suspend fun seek(position: Duration): DomainResult<Unit>

    suspend fun next(): DomainResult<Unit>

    suspend fun previous(): DomainResult<Unit>

}

interface PlaybackQueueControls {
    suspend fun insertNext(entry: QueueEntry, track: PlaybackTrack? = null): DomainResult<Unit>

    suspend fun append(entry: QueueEntry, track: PlaybackTrack? = null): DomainResult<Unit>

    suspend fun remove(id: UUID): DomainResult<Unit>

    suspend fun move(id: UUID, index: Int): DomainResult<Unit>

    suspend fun setShuffle(enabled: Boolean): DomainResult<Unit>

    suspend fun setRepeat(mode: RepeatMode): DomainResult<Unit>

    suspend fun restore(queue: PlaybackQueue, position: Duration): DomainResult<Unit>
}
