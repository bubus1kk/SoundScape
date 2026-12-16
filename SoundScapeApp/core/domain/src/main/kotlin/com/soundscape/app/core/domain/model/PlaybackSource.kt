package com.soundscape.app.core.domain.model

import java.net.URI
import java.time.Instant
import java.util.UUID

/** Stream or exact recording link returned by source resolution. */
sealed interface PlaybackSource {
    val trackId: UUID
    val provider: String?

    /** Temporary in-app URI with independent rights for caching and download. */
    data class InApp(
        override val trackId: UUID,
        val streamUri: URI,
        val expiresAt: Instant? = null,
        val cacheAllowed: Boolean = false,
        val downloadAllowed: Boolean = false,
        override val provider: String? = null,
        val downloadUri: URI? = null,
        val downloadExpiresAt: Instant? = null,
        val cacheVariant: String? = null,
    ) : PlaybackSource {
        /** Resolves expiry in the same clock context as its consumer. */
        fun isExpired(now: Instant): Boolean = expiresAt?.let { !now.isBefore(it) } ?: false

        /** Older sources may supply a single shared expiry for both URLs. */
        fun isDownloadExpired(now: Instant): Boolean =
            (downloadExpiresAt ?: expiresAt)?.let { !now.isBefore(it) } ?: false

        /** Keeps temporary stream credentials out of diagnostic output. */
        override fun toString(): String = "PlaybackSource.InApp(trackId=$trackId, provider=$provider)"
    }

    /** Exact external recording link, opened by an explicit user action. */
    data class External(
        override val trackId: UUID,
        val uri: URI,
        override val provider: String? = null,
    ) : PlaybackSource {
        /** Keeps the resolved link out of diagnostic output. */
        override fun toString(): String = "PlaybackSource.External(trackId=$trackId, provider=$provider)"
    }
}
