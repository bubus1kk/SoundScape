package com.soundscape.app.core.domain.model

import java.util.UUID
import kotlin.time.Duration

enum class TrackAvailability { IN_APP, EXTERNAL_ONLY }

data class Track(
    val id: UUID,
    val title: String,
    val artist: String,
    val duration: Duration,
    val availability: TrackAvailability,
) {
    fun validate(): DomainResult<Unit> = when {
        title.isBlank() -> invalid("title", "required")
        artist.isBlank() -> invalid("artist", "required")
        !duration.isFinite() || duration <= Duration.ZERO -> invalid("duration", "positive_finite")
        else -> DomainResult.Success(Unit)
    }
}
