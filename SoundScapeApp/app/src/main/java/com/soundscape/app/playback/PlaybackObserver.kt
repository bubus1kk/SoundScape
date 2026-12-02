package com.soundscape.app.playback

import com.soundscape.app.core.domain.model.ListeningEvent
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.PlaybackQueue
import com.soundscape.app.core.domain.model.PlaybackStatus
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private const val UI_INTERVAL_MS = 500L
private const val CHECKPOINT_MS = 5_000L
private const val SESSION_OBSERVERS = 1

internal data class PlaybackStarted(val scope: LocalAccountScope, val event: ListeningEvent)

internal class PlaybackObserver(private val runtime: PlaybackRuntime, private val selector: PlaybackSelection) {
    private val starts = MutableSharedFlow<PlaybackStarted>(extraBufferCapacity = 1)
    val historyStarts = starts.asSharedFlow()
    private var positionUpdates: Job? = null

    internal fun attach(value: PlaybackEngine) {
        check(runtime.engine == null)
        runtime.engine = value
    }

    internal fun detach(value: PlaybackEngine) {
        if (runtime.engine !== value) return
        val current = runtime.mutable.value
        val position = value.positionMs.takeIf { runtime.loaded != null && value.occurrence == current.queue.currentId }
        runtime.checkpoint()
        runtime.engine = null
        runtime.cancelSelection()
        positionUpdates?.cancel()
        val status = when (current.status) {
            PlaybackStatus.PLAYING, PlaybackStatus.BUFFERING -> PlaybackStatus.PAUSED
            else -> current.status
        }
        runtime.mutable.value = current.copy(status = status, position = position?.milliseconds ?: current.position)
    }

    internal fun onEngineEvent() {
        val player = runtime.engine?.takeUnless { runtime.syncAccount() } ?: return
        val current = runtime.mutable.value
        if (runtime.loaded == null || player.occurrence != current.queue.currentId) return
        val position = player.positionMs.milliseconds
        val failure = player.failure
        runtime.mutable.value = current.copy(position = position, duration = player.durationMs?.milliseconds)
        when {
            failure != null -> handleEngineFailure(failure)
            player.status == PlaybackStatus.ENDED && current.status != PlaybackStatus.ENDED -> complete(current.queue)
            else -> runtime.mutable.value = runtime.mutable.value.copy(status = player.status)
        }
        if (runtime.mutable.value.status == PlaybackStatus.PLAYING) {
            reportStart()
            startPositionUpdates()
        } else {
            positionUpdates?.cancel()
            if (current.status != runtime.mutable.value.status) runtime.checkpoint()
        }
    }

    private fun reportStart() {
        val entry = runtime.mutable.value.queue.current ?: return
        if (runtime.reportedOccurrence == entry.id) return
        runtime.reportedOccurrence = entry.id
        val owner = runtime.account.id?.let { LocalAccountScope.Account(it) } ?: LocalAccountScope.Guest
        val event = ListeningEvent(UUID.randomUUID(), entry.trackId, runtime.clock.instant())
        val started = PlaybackStarted(owner, event)
        if (!starts.tryEmit(started)) runtime.scope.launch { starts.emit(started) }
    }

    internal fun onForegroundDenied() {
        runtime.cancelSelection()
        runtime.engine?.pause()
        selector.fail(serviceFailure())
    }

    private fun complete(queue: PlaybackQueue) {
        val next = queue.advance(onCompletion = true)
        when {
            next == null -> runtime.mutable.value = runtime.mutable.value.copy(status = PlaybackStatus.ENDED)
            next == queue.currentId && runtime.loaded?.isExpired(runtime.clock.instant()) == false -> {
                runtime.reportedOccurrence = null
                runtime.mutable.value = runtime.mutable.value.copy(status = PlaybackStatus.BUFFERING,
                    position = Duration.ZERO)
                runtime.engine?.seek(0)
                runtime.engine?.play()
            }
            else -> selector.activate(queue.copy(currentId = next), skip = Direction.NEXT, exclude = queue.currentId)
        }
    }

    private fun handleEngineFailure(failure: PlaybackFailure) {
        val current = runtime.mutable.value
        if (failure.refreshSource && runtime.refreshAvailable) {
            selector.activate(current.queue, position = current.position, allowRefresh = false)
        } else selector.fail(failure)
    }

    private fun startPositionUpdates() {
        if (positionUpdates?.isActive == true) return
        positionUpdates = runtime.scope.launch {
            // The session observes queue changes. Only further subscribers consume live positions.
            runtime.mutable.subscriptionCount.map { it > SESSION_OBSERVERS }.distinctUntilChanged()
                .collectLatest { hasUi ->
                    val interval = if (hasUi) UI_INTERVAL_MS else CHECKPOINT_MS
                    while (runtime.mutable.value.status == PlaybackStatus.PLAYING) {
                        val position = runtime.engine?.takeUnless { runtime.syncAccount() }?.positionMs ?: break
                        runtime.mutable.value = runtime.mutable.value.copy(position = position.milliseconds)
                        if (position - runtime.savedPosition >= CHECKPOINT_MS) runtime.checkpoint(readEngine = false)
                        delay(interval)
                    }
                }
        }
    }

}
