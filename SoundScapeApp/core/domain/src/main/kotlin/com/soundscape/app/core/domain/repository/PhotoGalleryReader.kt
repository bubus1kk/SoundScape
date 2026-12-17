package com.soundscape.app.core.domain.repository

import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MediaImageRequest
import com.soundscape.app.core.domain.model.MediaShareToken
import java.util.UUID

enum class PhotoGalleryType { PIN, EVENT }

interface PhotoGalleryReader {
    suspend fun read(
        type: PhotoGalleryType, objectId: UUID, shareToken: MediaShareToken? = null,
    ): DomainResult<List<MediaImageRequest>>
}
