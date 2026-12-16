package com.soundscape.app.presentation.playlist

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.Playlist
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.repository.TrackMetadata
import com.soundscape.app.core.domain.model.ArtistCredit
import java.util.UUID

data class PlaylistOccurrence(
    val position: Int,
    val id: UUID,
    val title: String,
    val artist: String?,
    val availability: TrackAvailability?,
    val credits: List<ArtistCredit> = emptyList(),
) {
    constructor(position: Int, track: Track) : this(position, track.id, track.title, track.artist, track.availability)

    constructor(position: Int, track: TrackMetadata) :
        this(position, track.id, track.title, track.artists, null, track.credits)
}

data class PlaylistViewerContent(
    val id: UUID,
    val ownerId: UUID?,
    val title: String,
    val description: String?,
    val visibility: Visibility,
    val editorial: Boolean,
    val revision: Long?,
    val occurrences: List<PlaylistOccurrence>,
    val author: String? = null,
    val coverPath: String? = null,
) {
    constructor(playlist: Playlist, author: String? = null) : this(
        playlist.id, playlist.ownerId, playlist.title, playlist.description, playlist.visibility, playlist.isEditorial,
        playlist.revision, playlist.items.mapIndexed { position, item -> PlaylistOccurrence(position, item.track) },
        author, playlist.coverPath,
    )

    val playable = occurrences.filter { it.availability == TrackAvailability.IN_APP }
    val sharedOnly: Boolean get() = ownerId == null

    fun matches(query: String): List<PlaylistOccurrence> {
        val term = query.trim()
        return if (term.isEmpty()) occurrences else occurrences.filter {
            it.title.contains(term, ignoreCase = true) || it.artist?.contains(term, ignoreCase = true) == true
        }
    }

    fun canEdit(account: UUID?): Boolean = account != null && ownerId == account && !editorial
}

data class PlaylistViewerState(
    val content: PlaylistViewerContent? = null,
    val loading: Boolean = true,
    val failure: DomainError? = null,
) {
    val inaccessible: Boolean
        get() = when (failure) {
            DomainError.Forbidden, DomainError.NotFound, DomainError.InvalidShare, DomainError.ExpiredShare -> true
            else -> false
        }
}
