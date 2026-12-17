package com.soundscape.app.core.domain.model

import java.time.Instant
import java.time.LocalDate
import java.util.UUID

sealed interface LocalContentInput {
    data class Playlist(val input: PlaylistInput) : LocalContentInput
    data class Journey(val input: JourneyInput) : LocalContentInput

    data class Pin(
        val title: String = "",
        val coordinates: GeoPoint? = null,
        val trackIds: List<UUID> = emptyList(),
        val visibility: Visibility = Visibility.PRIVATE,
        val photos: List<MediaReference> = emptyList(),
        val description: String? = null,
        val visitDate: LocalDate? = null,
    ) : LocalContentInput
}

data class LocalContentDraft(
    val id: UUID,
    val scope: LocalAccountScope,
    val input: LocalContentInput,
    val updatedAt: Instant,
    val revision: Long,
    val basedOnServerRevision: Long? = null,
    val publishedRevision: Long? = null,
    val requestKey: UUID? = null,
)
