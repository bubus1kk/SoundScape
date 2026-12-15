package com.soundscape.app.presentation.editor

import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.usecase.SavePlaylistUseCase
import com.soundscape.app.core.domain.model.ArtistCredit
import java.util.UUID

data class EditorTrack(
    val id: UUID, val title: String, val artist: String?, val credits: List<ArtistCredit> = emptyList(),
)

data class PlaylistEditorForm(
    val input: PlaylistInput = PlaylistInput("", Visibility.PRIVATE, emptyList()),
    val tracks: Map<UUID, EditorTrack> = emptyMap(),
) {
    val valid: Boolean get() = SavePlaylistUseCase.validate(input) is DomainResult.Success

    fun add(track: EditorTrack): PlaylistEditorForm {
        if (input.trackIds.size == TRACK_LIMIT || track.id in input.trackIds) return this
        return copy(input = input.copy(trackIds = input.trackIds + track.id), tracks = tracks + (track.id to track))
    }

    fun remove(position: Int): PlaylistEditorForm =
        if (position in input.trackIds.indices) copy(input = input.copy(
            trackIds = input.trackIds.toMutableList().apply { removeAt(position) },
        )) else this

    fun move(from: Int, to: Int): PlaylistEditorForm {
        if (from !in input.trackIds.indices || to !in input.trackIds.indices || from == to) return this
        return copy(input = input.copy(trackIds = input.trackIds.toMutableList().apply { add(to, removeAt(from)) }))
    }
}

private const val TRACK_LIMIT = 100
