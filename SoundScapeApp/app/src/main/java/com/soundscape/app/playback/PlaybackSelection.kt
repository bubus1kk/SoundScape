package com.soundscape.app.playback

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PlaybackIssue
import com.soundscape.app.core.domain.model.PlaybackQueue
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.core.domain.model.PlaybackState
import com.soundscape.app.core.domain.model.PlaybackStatus
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.model.QueueEntry
import com.soundscape.app.core.domain.repository.PlaybackSourceResolver
import java.util.UUID
import kotlin.time.Duration
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal class PlaybackSelection(
    private val runtime: PlaybackRuntime,
    private val resolver: PlaybackSourceResolver,
    private val connect: suspend () -> Boolean,
) {
    fun activate(
        queue: PlaybackQueue,
        tracks: Map<UUID, PlaybackTrack> = runtime.mutable.value.tracks,
        position: Duration = Duration.ZERO,
        supplied: PlaybackSource.InApp? = null,
        skip: Direction? = null,
        exclude: UUID? = null,
        allowRefresh: Boolean = true,
    ) {
        runtime.cancelSelection()
        if (position == Duration.ZERO || queue.currentId != runtime.reportedOccurrence) {
            runtime.reportedOccurrence = null
        }
        runtime.mutable.value = PlaybackState(queue, PlaybackStatus.BUFFERING, position, tracks = tracks)
        runtime.engine?.pause()
        runtime.refreshAvailable = allowRefresh
        runtime.checkpoint(readEngine = false)
        val owner = runtime.account
        runtime.selection = runtime.scope.launch {
            if (runtime.engine == null && !connect()) {
                if (owner == runtime.identity()) fail(serviceFailure())
                return@launch
            }
            resolveSelection(owner, supplied, skip, exclude)
        }
    }

    private suspend fun resolveSelection(
        owner: PlaybackAccount,
        supplied: PlaybackSource.InApp?,
        skip: Direction?,
        exclude: UUID?,
    ) {
        val visited = mutableSetOf<UUID>()
        var entry = runtime.mutable.value.queue.current
        if (exclude != null && entry?.id != exclude) visited += exclude
        while (entry != null) {
            visited += entry.id
            val result = supplied?.let { DomainResult.Success(it) } ?: resolve(entry.trackId)
            currentCoroutineContext().ensureActive()
            val queue = runtime.mutable.value.queue
            if (owner != runtime.identity() || queue.currentId != entry.id) return
            val next = result.nextCandidate(entry, queue, skip, visited)
            if (next == null) {
                applySource(entry, result)
                entry = null
            } else {
                val current = runtime.mutable.value
                val skipped = if (result.external != null) current.skippedExternal + 1 else current.skippedExternal
                runtime.mutable.value = current.copy(queue = queue.copy(currentId = next), skippedExternal = skipped)
                entry = runtime.mutable.value.queue.current
            }
        }
    }

    private fun DomainResult<PlaybackSource>.nextCandidate(
        entry: QueueEntry,
        queue: PlaybackQueue,
        skip: Direction?,
        visited: Set<UUID>,
    ): UUID? {
        if (external?.trackId != entry.trackId && this != DomainResult.Failure(DomainError.NotFound)) return null
        return skip?.from(queue)?.takeUnless { it in visited }
    }

    private suspend fun resolve(trackId: UUID): DomainResult<PlaybackSource> {
        val result = resolver.resolve(trackId)
        val source = (result as? DomainResult.Success)?.value
        val needsRefresh = source is PlaybackSource.InApp && source.isExpired(runtime.clock.instant())
        return if (needsRefresh && runtime.refreshAvailable) {
            currentCoroutineContext().ensureActive()
            if (runtime.account != runtime.identity()) return DomainResult.Failure(DomainError.Unauthenticated)
            runtime.refreshAvailable = false
            resolver.resolve(trackId)
        } else result
    }

    private fun applySource(entry: QueueEntry, result: DomainResult<PlaybackSource>) {
        val current = runtime.mutable.value
        when (result) {
            is DomainResult.Failure -> fail(PlaybackFailure(result.error))
            is DomainResult.Success -> {
                val source = result.value
                when {
                    source.trackId != entry.trackId -> fail(PlaybackFailure(DomainError.PlaybackUnavailable))
                    source is PlaybackSource.External -> {
                        runtime.mutable.value = current.copy(status = PlaybackStatus.PAUSED, external = source)
                        runtime.checkpoint(readEngine = false)
                    }
                    source is PlaybackSource.InApp -> load(entry, current, source)
                }
            }
        }
    }

    private fun load(entry: QueueEntry, current: PlaybackState, source: PlaybackSource.InApp) {
        if (source.isExpired(runtime.clock.instant())) {
            fail(PlaybackFailure(DomainError.PlaybackSourceExpired(entry.trackId)))
            return
        }
        val player = runtime.engine ?: return fail(serviceFailure())
        runtime.loaded = source
        player.load(entry.id, current.tracks[entry.trackId] ?: PlaybackTrack(entry.trackId), source,
            current.position.inWholeMilliseconds)
    }

    fun fail(failure: PlaybackFailure) {
        runtime.mutable.value = runtime.mutable.value.copy(status = PlaybackStatus.FAILED,
            error = failure.error, issue = failure.issue)
        runtime.checkpoint(readEngine = false)
    }

}

internal fun serviceFailure() = PlaybackFailure(DomainError.PlaybackUnavailable, PlaybackIssue.SERVICE)

private val DomainResult<PlaybackSource>.external get() =
    (this as? DomainResult.Success)?.value as? PlaybackSource.External
