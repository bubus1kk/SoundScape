package com.soundscape.app.core.data

import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.Playlist
import com.soundscape.app.core.domain.model.PlaylistItem
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.repository.PlaylistRead
import com.soundscape.app.core.domain.repository.PlaylistReader
import com.soundscape.app.core.data.offline.OfflineMetadata
import com.soundscape.app.core.data.offline.canRetain
import com.soundscape.app.core.data.offline.safeMediaPath
import com.soundscape.app.core.network.GetPlaylistRequestDto
import com.soundscape.app.core.network.PlaylistDetailDto
import com.soundscape.app.core.network.PlaylistsApi
import com.soundscape.app.core.network.SessionCredential
import dagger.Lazy
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

private fun playlistUuid(value: String): UUID =
    UUID.fromString(value).also {
        require(it.toString().equals(value, ignoreCase = true))
    }

internal fun PlaylistDetailDto.toDomain(): Playlist {
    require(items.all { it.position > 0 })
    require(items.map { it.position }.distinct().size == items.size)

    val playlist = Playlist(
        id = playlistUuid(id),
        ownerId = playlistUuid(ownerId),
        title = title,
        visibility = Visibility.valueOf(visibility),
        items = items.sortedBy { it.position }.map {
            PlaylistItem(track = it.track.toDomain())
        },
        revision = revision,
        description = description,
        coverPath = coverPath,
        genreIds = genreIds,
        tagIds = tagIds,
        placeId = placeId?.let(::playlistUuid),
        isEditorial = isEditorial,
    )
    require(playlist.validateForRead() is DomainResult.Success)
    return playlist
}

@Singleton
class RemotePlaylistReader @Inject constructor(
    private val api: Lazy<PlaylistsApi>,
    private val call: RemoteCall,
    private val session: SupabaseProfileSession? = null,
    private val metadata: OfflineMetadata? = null,
) : PlaylistReader {
    override suspend fun get(id: UUID): DomainResult<Playlist> = read(id).result

    override suspend fun read(id: UUID): PlaylistRead {
        val retained = metadata?.read("PLAYLIST", "id/$id", PlaylistDetailDto.serializer(), { dto, account ->
            dto.takeIf { canRetain(it.ownerId, it.visibility, account) }
                ?.copy(coverPath = safeMediaPath(dto.coverPath))
        }) { fetch(id) }
        val result = retained?.result ?: fetch(id)
        return PlaylistRead(result.map { it.toDomain() }, retained?.retainedAfter)
    }

    private suspend fun fetch(id: UUID): DomainResult<PlaylistDetailDto> =
        session?.optional { get(id, it) } ?: get(id, SessionCredential.Guest)

    private suspend fun get(id: UUID, credential: SessionCredential?): DomainResult<PlaylistDetailDto> =
        call.execute(
            request = {
                api.get().get(GetPlaylistRequestDto(playlistId = id.toString()), credential)
            },
            map = {
                require(it.toDomain().id == id)
                it
            },
        )
}
