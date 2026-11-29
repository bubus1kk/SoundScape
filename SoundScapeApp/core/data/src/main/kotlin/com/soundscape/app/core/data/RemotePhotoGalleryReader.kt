package com.soundscape.app.core.data

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MediaImageRequest
import com.soundscape.app.core.domain.model.MediaObjectType
import com.soundscape.app.core.domain.model.MediaShareToken
import com.soundscape.app.core.domain.model.ShareKind
import com.soundscape.app.core.domain.model.ShareTarget
import com.soundscape.app.core.domain.repository.PhotoGalleryReader
import com.soundscape.app.core.domain.repository.PhotoGalleryType
import com.soundscape.app.core.network.PhotoGalleryApi
import com.soundscape.app.core.network.PhotoGalleryDto
import dagger.Lazy
import java.util.UUID
import javax.inject.Inject

/** Resolves ordered photo identifiers through PostgREST or the authorized link projection. */
class RemotePhotoGalleryReader @Inject constructor(
    private val api: Lazy<PhotoGalleryApi>,
    private val shares: RemoteShares,
    private val session: SupabaseProfileSession,
    private val remote: RemoteCall,
) : PhotoGalleryReader {
    /** Resolves fresh photo identities for the current reader or the supplied link proof. */
    override suspend fun read(type: PhotoGalleryType, objectId: UUID, shareToken: MediaShareToken?) =
        if (shareToken == null) readVisible(type, objectId) else {
            val kind = when (type) {
                PhotoGalleryType.PIN -> ShareKind.MUSIC_PIN
                PhotoGalleryType.EVENT -> ShareKind.TRAVEL_EVENT
            }
            shares.openPhotos(ShareTarget(kind, objectId), shareToken) { ids ->
                type.requests(objectId, ids, shareToken)
            }
        }

    private suspend fun readVisible(type: PhotoGalleryType, objectId: UUID): DomainResult<List<MediaImageRequest>> =
        session.optional { credential ->
            when (val result = remote.execute({
                when (type) {
                    PhotoGalleryType.PIN -> api.get().pin("eq.$objectId", credential)
                    PhotoGalleryType.EVENT -> api.get().event("eq.$objectId", credential)
                }
            }) { rows ->
                require(rows.size <= 1)
                rows.singleOrNull()?.let { type.requests(objectId, it.orderedIds(objectId), null) }
            }) {
                is DomainResult.Failure -> result
                is DomainResult.Success -> result.value?.let { DomainResult.Success(it) }
                    ?: DomainResult.Failure(DomainError.NotFound)
            }
        }
}

private fun PhotoGalleryDto.orderedIds(objectId: UUID): List<UUID> {
    id.toUuid(objectId)
    require(photos.all { it.position > 0 } && photos.map { it.position }.distinct().size == photos.size)
    return photos.sortedBy { it.position }.map { it.id.toUuid() }
}

private fun PhotoGalleryType.requests(
    objectId: UUID, photoIds: List<UUID>, shareToken: MediaShareToken?,
): List<MediaImageRequest> {
    require(photoIds.distinct().size == photoIds.size)
    val objectType = when (this) {
        PhotoGalleryType.PIN -> MediaObjectType.PIN
        PhotoGalleryType.EVENT -> MediaObjectType.EVENT
    }
    return photoIds.map { MediaImageRequest(objectType, objectId, it, shareToken) }
}
