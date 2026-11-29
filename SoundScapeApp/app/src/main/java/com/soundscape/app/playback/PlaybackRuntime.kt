package com.soundscape.app.playback

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PlaybackQueue
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.core.domain.model.PlaybackState
import com.soundscape.app.core.domain.model.PlaybackStatus
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.model.QueueEntry
import com.soundscape.app.core.domain.repository.ProfileSession
import java.time.Clock
import java.util.UUID
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val accepted = DomainResult.Success(Unit)

internal fun invalid(field: String) = DomainResult.Failure(DomainError.Validation(field, "outside_queue"))

internal data class PlaybackAccount(val id: UUID?, val signIn: UUID?)

internal enum class Direction {
    NEXT, PREVIOUS;

    fun from(queue: PlaybackQueue) = if (this == NEXT) queue.advance() else queue.previous()
}

internal fun shuffled(entries: List<QueueEntry>, current: UUID?): List<UUID> =
    listOfNotNull(current) + entries.map(QueueEntry::id).filterNot { it == current }.shuffled()

/** Shared playback state. Mutations run on the coordinator dispatcher; snapshot IO is serialized separately. */
internal class PlaybackRuntime(
    private val profile: ProfileSession,
    private val persistence: PlaybackPersistence,
    val scope: CoroutineScope,
    private val io: CoroutineContext,
    val clock: Clock,
) {
    val mutable = MutableStateFlow(PlaybackState())
    val state = mutable.asStateFlow()
    private val saves = Channel<PlaybackSnapshot?>(Channel.CONFLATED)
    var account = identity()
        private set
    var engine: PlaybackEngine? = null
    var loaded: PlaybackSource.InApp? = null
    var selection: Job? = null
    var refreshAvailable = true
    var savedPosition = 0L
        private set
    var reportedOccurrence: UUID? = null
    private val ready = scope.launch { initialize() }

    init {
        scope.launch(io) { for (snapshot in saves) persistence.write(snapshot) }
    }

    private suspend fun initialize() {
        profile.restore()
        val snapshot = withContext(io) { persistence.read() }
        account = identity()
        if (snapshot != null && snapshot.account == account.id) {
            mutable.value = restored(snapshot.queue, snapshot.positionMs.milliseconds, snapshot.tracks)
        } else if (snapshot != null) {
            saves.trySend(null)
        }
        scope.launch { profile.signInIdentity.collect { syncAccount() } }
    }

    fun checkpoint(readEngine: Boolean = true) {
        if (!ready.isCompleted || account != identity()) return
        val current = mutable.value
        val position = engine?.takeIf { readEngine && loaded != null && it.occurrence == current.queue.currentId }
            ?.positionMs ?: current.position.inWholeMilliseconds
        savedPosition = position
        saves.trySend(PlaybackSnapshot(account.id, current.queue, position, current.tracks))
    }

    fun replacePaused(queue: PlaybackQueue, position: Duration, tracks: Map<UUID, PlaybackTrack>) {
        cancelSelection()
        mutable.value = restored(queue, position, tracks)
        engine?.clear()
        checkpoint(readEngine = false)
    }

    fun updateQueue(queue: PlaybackQueue, tracks: Map<UUID, PlaybackTrack> = mutable.value.tracks) {
        mutable.value = mutable.value.copy(queue = queue, tracks = tracks)
        checkpoint()
    }

    fun cancelSelection() {
        selection?.cancel()
        selection = null
        loaded = null
    }

    fun isPlaybackRequested() = selection?.isActive == true || engine?.requested == true

    fun syncAccount(): Boolean {
        val actual = identity()
        if (actual == account) return false
        account = actual
        cancelSelection()
        mutable.value = PlaybackState()
        reportedOccurrence = null
        engine?.clear()
        saves.trySend(null)
        return true
    }

    fun identity() = PlaybackAccount(profile.accountId.value, profile.signInIdentity.value)

    suspend fun command(action: () -> DomainResult<Unit>): DomainResult<Unit> =
        withContext(scope.coroutineContext.minusKey(Job)) {
            ready.join()
            syncAccount()
            action()
        }

    private fun restored(queue: PlaybackQueue, position: Duration, tracks: Map<UUID, PlaybackTrack>) =
        PlaybackState(queue, if (queue.currentId == null) PlaybackStatus.IDLE else PlaybackStatus.PAUSED,
            position, tracks = tracks)

}
