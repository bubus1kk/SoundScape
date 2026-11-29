package com.soundscape.app.core.data

import com.soundscape.app.core.domain.model.CopiedPlaylist
import com.soundscape.app.core.domain.model.CreatedShare
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MediaShareToken
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.OpenedShare
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.PublicCollectionItem
import com.soundscape.app.core.domain.model.SavedPlaylistLink
import com.soundscape.app.core.domain.model.ShareKind
import com.soundscape.app.core.domain.model.ShareLookup
import com.soundscape.app.core.domain.model.ShareMetadata
import com.soundscape.app.core.domain.model.ShareTarget
import com.soundscape.app.core.domain.model.SocialState
import com.soundscape.app.core.domain.model.SocialTarget
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.repository.ShareRepository
import com.soundscape.app.core.domain.repository.SocialRepository
import com.soundscape.app.core.network.CollectionRequestDto
import com.soundscape.app.core.network.CopyPlaylistDto
import com.soundscape.app.core.network.ManageShareDto
import com.soundscape.app.core.network.OpenShareDto
import com.soundscape.app.core.network.OpenedShareDto
import com.soundscape.app.core.network.PublicCollectionRequestDto
import com.soundscape.app.core.network.ShareApi
import com.soundscape.app.core.network.SocialApi
import com.soundscape.app.core.network.SocialStateDto
import com.soundscape.app.core.network.SocialStateRequestDto
import dagger.Lazy
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/** JSON-only sharing for existing API clients. */
class RemoteShares @Inject constructor(
    private val api: Lazy<ShareApi>, private val session: SupabaseProfileSession, private val remote: RemoteCall,
) : ShareRepository {
    override suspend fun create(target: ShareTarget, expiresAt: Instant?): DomainResult<CreatedShare> {
        val dto = ManageShareDto("CREATE", target.kind.name, target.id.toString(), expiresAt?.toString())
        return session.authorized { credential ->
            remote.execute({ api.get().create(dto, credential) }) {
                require(it.objectType == target.kind.name && it.objectId.toUuid() == target.id)
                require(it.token.matches(ShareTokenPattern))
                require(it.routePath == "${target.routePath()}#${it.token}")
                CreatedShare(
                    ShareMetadata(it.shareId.toUuid(), target, it.expiresAt?.let(Instant::parse)), it.routePath,
                )
            }
        }
    }

    override suspend fun revoke(shareId: UUID) = session.authorized { credential ->
        val dto = ManageShareDto("REVOKE", shareId = shareId.toString())
        remote.execute({ api.get().revoke(dto, credential) }) { require(it.revoked) }
    }

    override suspend fun open(lookup: ShareLookup): DomainResult<OpenedShare> =
        openProjection(lookup) { target, dto -> OpenedShare(target, dto.title, target.routePath()) }

    internal suspend fun <T> openPhotos(
        target: ShareTarget, token: MediaShareToken, map: (List<UUID>) -> T,
    ): DomainResult<T> = openProjection(ShareLookup.Target(target, token.value)) { _, dto ->
        val photos = dto.payload["photoIds"] as? JsonArray ?: throw IllegalArgumentException("Missing photo IDs")
        map(photos.map {
            require(it is JsonPrimitive && it.isString)
            it.content.toUuid()
        })
    }

    private suspend fun <T> openProjection(
        lookup: ShareLookup, map: (ShareTarget, OpenedShareDto) -> T,
    ): DomainResult<T> {
        val dto = when (lookup) {
            is ShareLookup.Token -> OpenShareDto(token = lookup.value)
            is ShareLookup.Target -> OpenShareDto(lookup.target.kind.name, lookup.target.id.toString(), lookup.token)
        }
        return session.optional { credential ->
            remote.execute({ api.get().open(dto, credential) }) {
                val target = ShareTarget(ShareKind.valueOf(it.objectType), it.id.toUuid())
                require(it.title.isNotBlank() && (lookup !is ShareLookup.Target || lookup.target == target))
                map(target, it)
            }
        }
    }
}

private val ShareTokenPattern = Regex("[a-zA-Z0-9_-]{32,256}")

private fun ShareTarget.routePath() = "/share/${kind.name}/$id"

/** Server-authoritative interactions, independent copies and collection pagination. */
class RemoteSocial @Inject constructor(
    private val api: Lazy<SocialApi>, private val session: SupabaseProfileSession, private val remote: RemoteCall,
) : SocialRepository {
    override suspend fun read(target: SocialTarget) = session.optional { credential ->
        remote.execute({ api.get().state(target.toDto(), credential) }, SocialStateDto::toDomain)
    }

    override suspend fun set(target: SocialTarget, active: Boolean) = session.authorized { credential ->
        remote.execute({ api.get().state(target.toDto(active), credential) }, SocialStateDto::toDomain)
    }

    override suspend fun favorites(page: PageRequest) = session.authorized { credential ->
        val dto = CollectionRequestDto("FAVORITE", page.limit, page.offset)
        remote.execute({ api.get().favorites(dto, credential) }) {
            it.toDomain(page) { item -> item.toDomain() }
        }
    }

    override suspend fun savedPlaylists(page: PageRequest) = session.authorized { credential ->
        val dto = CollectionRequestDto("SAVED_PLAYLIST", page.limit, page.offset)
        remote.execute({ api.get().savedPlaylists(dto, credential) }) {
            it.toDomain(page) { item ->
                val playlist = item.toDomain()
                require(playlist.visibility == Visibility.PUBLIC)
                SavedPlaylistLink(playlist)
            }
        }
    }

    override suspend fun copyPlaylist(
        sourceId: UUID, copyId: UUID, idempotencyKey: UUID,
    ): DomainResult<CopiedPlaylist> =
        session.storage.withSession { bound ->
            val owner = bound.tokens.id
            val dto = CopyPlaylistDto(sourceId.toString(), copyId.toString(), idempotencyKey.toString())
            session.writeContent(MutationIdentity(owner, copyId, idempotencyKey)) { credential ->
                remote.execute({ api.get().copy(dto, credential) }) {
                    val playlist = it.toDomain()
                    require(playlist.id == copyId && copyId != sourceId && playlist.ownerId == owner)
                    require(playlist.visibility == Visibility.PRIVATE)
                    CopiedPlaylist(sourceId, playlist)
                }
            }
        }

    override suspend fun publicCollection(profileId: UUID, kind: ShareKind, page: PageRequest) =
        remote.execute({
            val dto = PublicCollectionRequestDto(profileId.toString(), kind.name, page.limit, page.offset)
            api.get().publicCollection(dto)
        }) {
            it.toDomain(page) { item ->
                require(item.kind == kind.name && item.title.isNotBlank())
                PublicCollectionItem(ShareTarget(kind, item.id.toUuid()), item.title)
            }
        }
}

private fun SocialTarget.toDto(active: Boolean? = null) = SocialStateRequestDto(kind.name, id.toString(), active)

private fun SocialStateDto.toDomain(): SocialState {
    require((count ?: 0) >= 0)
    return SocialState(active, count)
}
