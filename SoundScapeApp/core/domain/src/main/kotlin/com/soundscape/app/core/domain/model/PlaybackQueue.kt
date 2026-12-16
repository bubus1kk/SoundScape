package com.soundscape.app.core.domain.model

import java.util.UUID
import kotlin.time.Duration

data class QueueEntry(val id: UUID, val trackId: UUID)

data class PlaybackTrack(
    val id: UUID,
    val title: String? = null,
    val artist: String? = null,
    val credits: List<ArtistCredit> = emptyList(),
)

enum class RepeatMode { OFF, ONE, ALL }

enum class PlaybackStatus { IDLE, BUFFERING, PLAYING, PAUSED, ENDED, FAILED }

enum class PlaybackIssue { AUDIO_FOCUS, DECODING, FORMAT, SERVICE, PLAYER }

data class PlaybackState(
    val queue: PlaybackQueue = PlaybackQueue(),
    val status: PlaybackStatus = PlaybackStatus.IDLE,
    val position: Duration = Duration.ZERO,
    val duration: Duration? = null,
    val error: DomainError? = null,
    val tracks: Map<UUID, PlaybackTrack> = emptyMap(),
    val external: PlaybackSource.External? = null,
    val issue: PlaybackIssue? = null,
    val skippedExternal: Int = 0,
)

data class PlaybackQueue(
    val entries: List<QueueEntry> = emptyList(),
    val currentId: UUID? = null,
    val repeat: RepeatMode = RepeatMode.OFF,
    val shuffleOrder: List<UUID>? = null,
) {
    init {
        val ids = entries.map { it.id }.toSet()
        require(ids.size == entries.size && (currentId == null || currentId in ids))
        require(shuffleOrder == null || (shuffleOrder.size == ids.size && shuffleOrder.toSet() == ids))
    }

    val current: QueueEntry? get() = entries.firstOrNull { it.id == currentId }

    fun insertNext(entry: QueueEntry): PlaybackQueue = insert(entry, next = true)

    fun append(entry: QueueEntry): PlaybackQueue = insert(entry, next = false)

    fun remove(id: UUID): PlaybackQueue {
        val updatedCurrent = if (currentId == id) advance() else currentId
        return copy(
            entries = entries.filterNot { it.id == id },
            currentId = updatedCurrent?.takeUnless { it == id },
            shuffleOrder = shuffleOrder?.filterNot { it == id },
        )
    }

    fun move(id: UUID, index: Int): DomainResult<PlaybackQueue> {
        val order = order()
        val error = when {
            id !in order -> DomainResult.Failure(DomainError.NotFound)
            index !in order.indices -> invalid("index", "outside_queue")
            else -> null
        }
        if (error != null) return error
        val moved = order.toMutableList().apply { remove(id); add(index, id) }
        val byId = entries.associateBy { it.id }
        return DomainResult.Success(
            if (shuffleOrder == null) copy(entries = moved.map(byId::getValue)) else copy(shuffleOrder = moved),
        )
    }

    fun advance(onCompletion: Boolean = false): UUID? {
        if (onCompletion && repeat == RepeatMode.ONE && currentId != null) return currentId
        val order = order()
        val next = order.indexOf(currentId) + 1
        return order.getOrNull(next) ?: order.firstOrNull().takeIf { repeat == RepeatMode.ALL }
    }

    fun previous(): UUID? {
        val order = order()
        return order.getOrNull(order.indexOf(currentId) - 1)
            ?: order.lastOrNull().takeIf { repeat == RepeatMode.ALL && currentId != null }
    }

    private fun order(): List<UUID> = shuffleOrder ?: entries.map { it.id }

    private fun insert(entry: QueueEntry, next: Boolean): PlaybackQueue {
        val index = if (next) entries.indexOfFirst { it.id == currentId } + 1 else entries.size
        val updated = entries.toMutableList().apply { add(index, entry) }
        val shuffled = shuffleOrder?.toMutableList()?.apply {
            add(if (next) indexOf(currentId) + 1 else size, entry.id)
        }
        return copy(entries = updated, shuffleOrder = shuffled)
    }
}
