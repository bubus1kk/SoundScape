package com.soundscape.app.core.domain.model

import java.time.LocalDate
import java.util.UUID

data class DiaryQuery(
    val page: PageRequest = PageRequest(),
    val from: LocalDate? = null,
    val until: LocalDate? = null,
    val locationQuery: String? = null,
    val mapOnly: Boolean = false,
)

enum class SocialKind { PLAYLIST_LIKE, PIN_LIKE, FAVORITE, SAVED_PLAYLIST }

data class SocialTarget(val kind: SocialKind, val id: UUID)

data class SocialState(val active: Boolean, val count: Long? = null)

data class PlaylistSummary(
    val id: UUID,
    val ownerId: UUID,
    val title: String,
    val visibility: Visibility,
    val revision: Long,
    val isEditorial: Boolean,
    val description: String? = null,
    val coverPath: String? = null,
    val placeId: UUID? = null,
    val genreIds: List<Int> = emptyList(),
    val tagIds: List<Int> = emptyList(),
)

data class SavedPlaylistLink(val source: PlaylistSummary)

data class CopiedPlaylist(val sourceId: UUID, val playlist: Playlist)

data class PublicCollectionItem(val target: ShareTarget, val title: String)
