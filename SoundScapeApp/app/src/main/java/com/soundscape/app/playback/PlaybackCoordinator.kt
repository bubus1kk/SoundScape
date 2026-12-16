package com.soundscape.app.playback

import com.soundscape.app.core.domain.repository.PlaybackController
import com.soundscape.app.core.domain.repository.PlaybackSourceResolver
import com.soundscape.app.core.domain.repository.ProfileSession
import java.time.Clock
import java.util.UUID
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope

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

    /** Returns the current source decision on the player dispatcher, without exposing URLs. */
    fun downloadAllowed(track: UUID): Boolean? {
        val source = runtime.loaded
            ?: return runtime.state.value.external?.takeIf { it.trackId == track }?.let { false }
        return source.downloadAllowed.takeIf {
            runtime.identity() == runtime.account && source.trackId == track &&
                source.streamUri.scheme != LOCAL_CACHE_SCHEME
        }
    }
}
