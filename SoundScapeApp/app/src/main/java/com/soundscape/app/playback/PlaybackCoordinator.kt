package com.soundscape.app.playback

import com.soundscape.app.core.domain.model.AuthorizedDownload
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.repository.PlaybackController
import com.soundscape.app.core.domain.repository.PlaybackSourceResolver
import com.soundscape.app.core.domain.repository.ProfileSession
import java.time.Clock
import java.util.UUID
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext

internal class PlaybackCoordinator private constructor(
    private val runtime: PlaybackRuntime,
    selection: PlaybackSelection,
    private val observer: PlaybackObserver = PlaybackObserver(runtime, selection),
) : PlaybackController by PlaybackCommands(runtime, selection) {
    constructor(
        resolver: PlaybackSourceResolver,
        profile: ProfileSession,
        persistence: PlaybackPersistence,
        connect: suspend () -> Boolean,
        scope: CoroutineScope,
        io: CoroutineContext,
        clock: Clock = Clock.systemUTC(),
    ) : this(PlaybackRuntime(profile, persistence, scope, io, clock), resolver, connect)

    private constructor(
        runtime: PlaybackRuntime,
        resolver: PlaybackSourceResolver,
        connect: suspend () -> Boolean,
    ) : this(runtime, PlaybackSelection(runtime, resolver, connect))

    /** Emits actual playback starts for a future local ListeningHistory adapter. */
    val historyStarts = observer.historyStarts

    fun attach(engine: PlaybackEngine) = observer.attach(engine)
    fun detach(engine: PlaybackEngine) = observer.detach(engine)
    fun onEngineEvent() = observer.onEngineEvent()
    fun onForegroundDenied() = observer.onForegroundDenied()
    fun checkpoint() = runtime.checkpoint()

    suspend fun downloadGrant(occurrence: UUID): AuthorizedDownload? =
        withContext(runtime.scope.coroutineContext.minusKey(Job)) {
            val current = runtime.state.value.queue.current ?: return@withContext null
            val source = runtime.loaded ?: return@withContext null
            if (runtime.identity() != runtime.account || current.id != occurrence) return@withContext null
            if (source.trackId != current.trackId || source.downloadUri?.scheme != "https") return@withContext null
            (AuthorizedDownload.from(source, runtime.clock.instant()) as? DomainResult.Success)?.value
        }
}
