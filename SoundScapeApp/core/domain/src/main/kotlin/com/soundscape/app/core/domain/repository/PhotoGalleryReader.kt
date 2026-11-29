package com.soundscape.app.core.domain.repository

import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MediaImageRequest
import com.soundscape.app.core.domain.model.MediaShareToken
import java.util.UUID

/** Content types with ordered photo attachments. */
enum class PhotoGalleryType { PIN, EVENT }

/** Reads the identifiers needed to resolve a pin or event gallery. */
interface PhotoGalleryReader {
    /**
     * Returns image requests in attachment order. An accessible object with no photos returns an
     * empty list. A supplied link proof is checked by the share resolver for the selected object.
     */
    suspend fun read(
        type: PhotoGalleryType, objectId: UUID, shareToken: MediaShareToken? = null,
    ): DomainResult<List<MediaImageRequest>>
}
