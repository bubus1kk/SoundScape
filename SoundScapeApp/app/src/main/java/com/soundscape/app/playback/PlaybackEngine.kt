package com.soundscape.app.playback

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.PlaybackIssue
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.core.domain.model.PlaybackStatus
import com.soundscape.app.core.domain.model.PlaybackTrack
import java.util.UUID

internal data class PlaybackFailure(
    val error: DomainError,
    val issue: PlaybackIssue? = null,
    val refreshSource: Boolean = false,
)

internal interface PlaybackEngine {
    val occurrence: UUID?
    val positionMs: Long
    val durationMs: Long?
    val status: PlaybackStatus
    val requested: Boolean
    val failure: PlaybackFailure?

    fun load(id: UUID, track: PlaybackTrack, source: PlaybackSource.InApp, positionMs: Long)
    fun clear()
    fun play()
    fun pause()
    fun seek(positionMs: Long)
}
