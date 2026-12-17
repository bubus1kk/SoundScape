package com.soundscape.app.playback

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PlaybackQueue
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.core.domain.model.PlaybackStatus
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.model.QueueEntry
import com.soundscape.app.core.domain.model.RepeatMode
import com.soundscape.app.core.domain.repository.PlaybackController
import com.soundscape.app.core.domain.repository.PlaybackQueueControls
import java.util.UUID
import kotlin.time.Duration

internal class PlaybackCommands(
    private val runtime: PlaybackRuntime,
    private val sourceSelection: PlaybackSelection,
) : PlaybackQueueEditor(runtime, sourceSelection), PlaybackController {
    override val state = runtime.state

    override suspend fun play(tracks: List<PlaybackTrack>, startIndex: Int) = runtime.command {
        if (startIndex !in tracks.indices) return@command invalid("index")
        val entries = tracks.map { QueueEntry(UUID.randomUUID(), it.id) }
        sourceSelection.activate(newQueue(entries, entries[startIndex].id), tracks.associateBy(PlaybackTrack::id))
        accepted
    }

    override suspend fun playQueue(
        entries: List<QueueEntry>,
        tracks: Map<UUID, PlaybackTrack>,
        startId: UUID,
        shuffle: Boolean,
    ) = runtime.command {
        val ids = entries.map(QueueEntry::id).toSet()
        if (ids.size != entries.size || startId !in ids) return@command invalid("entries")
        val order = if (shuffle) shuffled(entries, startId) else null
        val queue = PlaybackQueue(entries, startId, runtime.mutable.value.queue.repeat, order)
        sourceSelection.activate(queue, tracks)
        accepted
    }

    override suspend fun play(source: PlaybackSource.InApp, track: PlaybackTrack?) = runtime.command {
        if (track != null && source.trackId != track.id) return@command invalid("trackId")
        if (source.isExpired(runtime.clock.instant())) {
            return@command DomainResult.Failure(DomainError.PlaybackSourceExpired(source.trackId))
        }
        val entry = QueueEntry(UUID.randomUUID(), source.trackId)
        val metadata = track?.let { mapOf(it.id to it) } ?: runtime.mutable.value.tracks
        sourceSelection.activate(newQueue(listOf(entry), entry.id), metadata, supplied = source)
        accepted
    }

    override suspend fun select(id: UUID) = runtime.command {
        val queue = runtime.mutable.value.queue
        if (queue.entries.none { it.id == id }) return@command DomainResult.Failure(DomainError.NotFound)
        sourceSelection.activate(queue.copy(currentId = id))
        accepted
    }

    override suspend fun resume() = runtime.command {
        val current = runtime.mutable.value
        val queue = current.queue
        if (runtime.selection?.isActive == true) return@command accepted
        val id = queue.currentId ?: queue.advance()
            ?: return@command DomainResult.Failure(DomainError.NotFound)
        val position = if (current.status == PlaybackStatus.ENDED) Duration.ZERO else current.position
        val player = runtime.engine
        if (player?.occurrence == id && runtime.loaded?.isExpired(runtime.clock.instant()) == false &&
            current.status != PlaybackStatus.FAILED
        ) {
            if (current.status == PlaybackStatus.ENDED) player.seek(0)
            player.play()
        } else {
            sourceSelection.activate(queue.copy(currentId = id), position = position)
        }
        accepted
    }

    override suspend fun pause() = runtime.command {
        if (runtime.selection?.isActive == true) {
            runtime.selection?.cancel()
            runtime.mutable.value = runtime.mutable.value.copy(status = PlaybackStatus.PAUSED)
        }
        runtime.engine?.pause()
        runtime.checkpoint()
        accepted
    }

    override suspend fun seek(position: Duration) = runtime.command {
        val current = runtime.mutable.value
        if (current.queue.current == null) return@command DomainResult.Failure(DomainError.NotFound)
        if (!position.isFinite() || position.isNegative()) return@command invalid("position")
        val target = current.duration?.let { position.coerceAtMost(it) } ?: position
        runtime.mutable.value = current.copy(position = target)
        runtime.engine?.takeIf { runtime.loaded != null && it.occurrence == current.queue.currentId }
            ?.seek(target.inWholeMilliseconds)
        runtime.checkpoint(readEngine = false)
        accepted
    }

    override suspend fun next() = runtime.command { navigate(Direction.NEXT) }
    override suspend fun previous() = runtime.command { navigate(Direction.PREVIOUS) }

    private fun newQueue(entries: List<QueueEntry>, current: UUID): PlaybackQueue {
        val previous = runtime.mutable.value.queue
        val shuffle = previous.shuffleOrder?.let { shuffled(entries, current) }
        return PlaybackQueue(entries, current, previous.repeat, shuffle)
    }

    private fun navigate(direction: Direction): DomainResult<Unit> {
        val current = runtime.mutable.value
        val id = direction.from(current.queue) ?: return DomainResult.Failure(DomainError.NotFound)
        sourceSelection.activate(current.queue.copy(currentId = id), skip = direction,
            exclude = current.queue.currentId)
        return accepted
    }
}

internal open class PlaybackQueueEditor(
    private val runtime: PlaybackRuntime,
    private val selector: PlaybackSelection,
) : PlaybackQueueControls {
    override suspend fun insertNext(entry: QueueEntry, track: PlaybackTrack?) = runtime.command {
        insert(entry, track, next = true)
    }

    override suspend fun append(entry: QueueEntry, track: PlaybackTrack?) = runtime.command {
        insert(entry, track, next = false)
    }

    override suspend fun remove(id: UUID) = runtime.command {
        val current = runtime.mutable.value
        val queue = current.queue
        if (queue.entries.none { it.id == id }) return@command DomainResult.Failure(DomainError.NotFound)
        val updated = queue.remove(id)
        val remaining = updated.entries.mapTo(mutableSetOf(), QueueEntry::trackId)
        val tracks = current.tracks.filterKeys { it in remaining }
        when {
            queue.currentId != id -> runtime.updateQueue(updated, tracks)
            updated.currentId != null && runtime.isPlaybackRequested() ->
                selector.activate(updated, tracks, skip = Direction.NEXT)
            else -> runtime.replacePaused(updated, Duration.ZERO, tracks)
        }
        accepted
    }

    override suspend fun move(id: UUID, index: Int) = runtime.command {
        when (val result = runtime.mutable.value.queue.move(id, index)) {
            is DomainResult.Success -> {
                runtime.updateQueue(result.value)
                accepted
            }
            is DomainResult.Failure -> result
        }
    }

    override suspend fun setShuffle(enabled: Boolean) = runtime.command {
        val queue = runtime.mutable.value.queue
        if (enabled != (queue.shuffleOrder != null)) {
            val order = if (enabled) shuffled(queue.entries, queue.currentId) else null
            runtime.updateQueue(queue.copy(shuffleOrder = order))
        }
        accepted
    }

    override suspend fun setRepeat(mode: RepeatMode) = runtime.command {
        runtime.updateQueue(runtime.mutable.value.queue.copy(repeat = mode))
        accepted
    }

    override suspend fun restore(queue: PlaybackQueue, position: Duration) = runtime.command {
        if (!position.isFinite() || position.isNegative()) return@command invalid("position")
        runtime.replacePaused(queue, position, emptyMap())
        accepted
    }

    private fun insert(entry: QueueEntry, track: PlaybackTrack?, next: Boolean): DomainResult<Unit> {
        val current = runtime.mutable.value
        val queue = current.queue
        return when {
            queue.entries.any { it.id == entry.id } -> DomainResult.Failure(DomainError.AlreadyExists)
            track != null && track.id != entry.trackId -> invalid("trackId")
            else -> {
                val tracks = if (track == null) current.tracks else current.tracks + (track.id to track)
                runtime.updateQueue(if (next) queue.insertNext(entry) else queue.append(entry), tracks)
                accepted
            }
        }
    }
}
