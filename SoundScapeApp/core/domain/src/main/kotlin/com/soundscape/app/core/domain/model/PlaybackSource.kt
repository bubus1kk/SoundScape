package com.soundscape.app.core.domain.model

import java.net.URI
import java.time.Instant
import java.util.UUID

sealed interface PlaybackSource {
    val trackId: UUID
    val provider: String?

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
        fun isExpired(now: Instant): Boolean = expiresAt?.let { !now.isBefore(it) } ?: false

        fun isDownloadExpired(now: Instant): Boolean =
            (downloadExpiresAt ?: expiresAt)?.let { !now.isBefore(it) } ?: false

        override fun toString(): String = "PlaybackSource.InApp(trackId=$trackId, provider=$provider)"
    }

    data class External(
        override val trackId: UUID,
        val uri: URI,
        override val provider: String? = null,
    ) : PlaybackSource {
        override fun toString(): String = "PlaybackSource.External(trackId=$trackId, provider=$provider)"
    }
}
