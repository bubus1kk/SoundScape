package com.soundscape.app.core.data

import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.Playlist
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.PlaylistSummary
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.repository.ContentScope
import com.soundscape.app.core.domain.repository.PlaylistLibrary
import com.soundscape.app.core.data.offline.OfflineMetadata
import com.soundscape.app.core.data.offline.canRetain
import com.soundscape.app.core.data.offline.invalidateOnSuccess
import com.soundscape.app.core.data.offline.retainedRead
import com.soundscape.app.core.data.offline.safeMediaPath
import com.soundscape.app.core.network.OffsetPageDto
import com.soundscape.app.core.network.PlaylistGenerationApi
import com.soundscape.app.core.network.PlaylistLibraryApi
import com.soundscape.app.core.network.PlaylistSummaryDto
import com.soundscape.app.core.network.ScopedOffsetDto
import com.soundscape.app.core.network.SessionCredential
import dagger.Lazy
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Combines the existing playlist reader with library operations and versioned writes. */
@Singleton
class RemotePlaylistLibrary @Inject constructor(
    private val api: Lazy<PlaylistLibraryApi>,
    private val writer: Lazy<PlaylistGenerationApi>,
    private val reader: RemotePlaylistReader,
    private val remote: RemoteCall,
    private val session: SupabaseProfileSession,
    private val metadata: OfflineMetadata? = null,
) : PlaylistLibrary {
    override suspend fun get(id: UUID) = reader.get(id)

    override suspend fun list(scope: ContentScope, page: PageRequest): DomainResult<Page<PlaylistSummary>> {
        val dto = ScopedOffsetDto(scope.name, page.limit, page.offset)
        val request: suspend (SessionCredential) -> DomainResult<OffsetPageDto<PlaylistSummaryDto>> = { credential ->
            remote.execute({ api.get().list(dto, credential) }) {
                it.toDomain(page) { item -> item.toDomain() }
                it
            }
        }
        return metadata.retainedRead("PLAYLIST", "list/$scope/${page.limit}/${page.offset}",
            OffsetPageDto.serializer(PlaylistSummaryDto.serializer()), { items, account ->
                items.takeIf { list -> list.items.all { canRetain(it.ownerId, it.visibility, account) } }
                    ?.copy(items = items.items.map { it.copy(coverPath = safeMediaPath(it.coverPath)) })
            }) {
            if (scope == ContentScope.MINE) session.authorized(request = request) else session.optional(request)
        }.map { it.toDomain(page) { item -> item.toDomain() } }
    }

    override suspend fun create(id: UUID, input: PlaylistInput) = save(id, input, null, null)

    override suspend fun update(id: UUID, expectedRevision: Long, input: PlaylistInput) =
        save(id, input, expectedRevision, null)

    override suspend fun save(mutation: MutationIdentity, input: PlaylistInput) =
        save(mutation.objectId, input, mutation.expectedRevision, mutation)

    private suspend fun save(
        id: UUID, input: PlaylistInput, revision: Long?, mutation: MutationIdentity?,
    ): DomainResult<Playlist> {
        val dto = input.toSaveDto(id, revision).copy(idempotencyKey = mutation?.idempotencyKey?.toString())
        return session.writeContent(mutation) { credential ->
            remote.execute({ writer.get().save(dto, credential) }) {
                it.toDomain().also { playlist -> require(playlist.id == id) }
            }
        }.invalidateOnSuccess(metadata, "PLAYLIST")
    }

    override suspend fun delete(mutation: MutationIdentity) =
        session.delete(remote, mutation) { dto, credential -> api.get().delete(dto, credential) }
            .invalidateOnSuccess(metadata, "PLAYLIST")
}

internal fun PlaylistSummaryDto.toDomain(): PlaylistSummary {
    require(title.isNotBlank() && revision > 0)
    return PlaylistSummary(
        id.toUuid(), ownerId.toUuid(), title, Visibility.valueOf(visibility), revision, isEditorial,
        description, coverPath, placeId?.toUuid(), genreIds, tagIds,
    )
}
