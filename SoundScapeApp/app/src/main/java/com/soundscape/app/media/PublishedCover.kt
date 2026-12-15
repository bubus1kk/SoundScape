package com.soundscape.app.media

import com.soundscape.app.core.domain.model.MediaImageRequest
import com.soundscape.app.core.domain.model.MediaObjectType

private const val OFFLINE_TRUST_MS = 60 * 60 * 1000L
private val immutableCover = Regex(
    "editorial/(?:capitals/v1/[a-z0-9-]+-[a-f0-9]{16}|" +
        "covers/[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12})[.](?:png|webp|jpe?g)",
)

/** A hint for revalidation, never an authorization decision. */
internal data class PublishedCover(val request: MediaImageRequest, val path: String) {
    init {
        require(request.shareToken == null)
        require(request.objectType == MediaObjectType.PLACE || request.objectType == MediaObjectType.PLAYLIST)
        require(immutableCover.matches(path))
    }
}

internal fun MediaImageRequest.coverModel(path: String?): Any {
    if (shareToken != null || path == null || !immutableCover.matches(path)) return this
    return when (objectType) {
        MediaObjectType.PLACE, MediaObjectType.PLAYLIST -> PublishedCover(this, path)
        else -> this
    }
}

internal fun validProof(timestamp: Long?, now: Long): Boolean =
    timestamp != null && timestamp > 0 && now >= timestamp && now - timestamp < OFFLINE_TRUST_MS
