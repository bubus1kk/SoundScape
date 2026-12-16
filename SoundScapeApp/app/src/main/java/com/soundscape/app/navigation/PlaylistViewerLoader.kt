package com.soundscape.app.navigation

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MediaShareToken
import com.soundscape.app.core.domain.model.SharedPlaylist
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.repository.PlaylistReader
import com.soundscape.app.core.domain.repository.ProfileRepository
import com.soundscape.app.core.domain.repository.ShareRepository
import com.soundscape.app.core.domain.repository.TrackMetadataReader
import com.soundscape.app.presentation.playlist.PlaylistOccurrence
import com.soundscape.app.presentation.playlist.PlaylistViewerContent
import com.soundscape.app.presentation.playlist.PlaylistViewerState
import java.util.UUID
import javax.inject.Inject

internal class PlaylistViewerLoader @Inject constructor(
    private val reader: PlaylistReader,
    private val profiles: ProfileRepository,
    private val shares: ShareRepository,
    private val metadata: TrackMetadataReader,
) {
    suspend fun read(id: UUID, account: UUID?, previous: PlaylistViewerContent?): PlaylistViewerState {
        val response = reader.read(id)
        return when (val result = response.result) {
            is DomainResult.Success -> {
                val playlist = result.value
                val authorized = playlist.visibility == Visibility.PUBLIC || playlist.ownerId == account
                if (playlist.id == id && authorized) {
                    val author = previous?.takeIf { it.ownerId == playlist.ownerId }?.author
                    PlaylistViewerState(PlaylistViewerContent(playlist, author), loading = false,
                        failure = response.retainedAfter?.error)
                } else failed(DomainError.Forbidden)
            }
            is DomainResult.Failure -> failed(result.error)
        }
    }

    suspend fun readShared(id: UUID, token: MediaShareToken?): PlaylistViewerState {
        if (token == null) return failed(DomainError.InvalidShare)
        return when (val result = shares.openPlaylist(id, token)) {
            is DomainResult.Success -> if (result.value.id == id) readSharedTracks(result.value)
                else failed(DomainError.InvalidShare)
            is DomainResult.Failure -> failed(result.error)
        }
    }

    suspend fun author(playlist: PlaylistViewerContent, account: UUID?): String? {
        val authorId = playlist.ownerId?.takeUnless { it == account || playlist.editorial } ?: return null
        val profile = profiles.public(authorId)
        return (profile as? DomainResult.Success)?.value?.user?.displayName
    }

    private suspend fun readSharedTracks(payload: SharedPlaylist): PlaylistViewerState =
        when (val result = metadata.read(payload.trackIds.distinct())) {
            is DomainResult.Success -> {
                val tracks = result.value.associateBy { it.id }
                if (tracks.keys.containsAll(payload.trackIds)) {
                    val occurrences = payload.trackIds.mapIndexed { position, trackId ->
                        PlaylistOccurrence(position, tracks.getValue(trackId))
                    }
                    PlaylistViewerState(PlaylistViewerContent(payload.id, null, payload.title, payload.description,
                        Visibility.UNLISTED, false, null, occurrences), loading = false)
                } else failed(DomainError.Server)
            }
            is DomainResult.Failure -> failed(result.error)
        }

    private fun failed(error: DomainError) = PlaylistViewerState(loading = false, failure = error)
}
