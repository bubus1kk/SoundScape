package com.soundscape.app.core.domain.model

import java.time.Instant
import java.util.UUID

private const val BYTES_PER_MEGABYTE = 1_000_000L
private const val BYTES_PER_GIGABYTE = 1_000 * BYTES_PER_MEGABYTE
private const val SMALL_CACHE_MEGABYTES = 500

enum class AudioCacheLimit(val bytes: Long) {
    MB_500(SMALL_CACHE_MEGABYTES * BYTES_PER_MEGABYTE), GB_1(BYTES_PER_GIGABYTE), GB_2(2 * BYTES_PER_GIGABYTE),
}

data class CachedTrackMetadata(val track: Track, val refreshedAt: Instant)

data class CachedAudio(val trackId: UUID, val bytes: Long, val complete: Boolean) {
    fun canPlayOffline(source: PlaybackSource.InApp): Boolean =
        complete && bytes > 0 && source.trackId == trackId && source.cacheAllowed
}

class AuthorizedDownload private constructor(val source: PlaybackSource.InApp) {
    companion object {
        fun from(source: PlaybackSource.InApp, now: Instant): DomainResult<AuthorizedDownload> = when {
            !source.downloadAllowed -> DomainResult.Failure(DomainError.Forbidden)
            source.isDownloadExpired(now) -> DomainResult.Failure(DomainError.PlaybackSourceExpired(source.trackId))
            else -> DomainResult.Success(AuthorizedDownload(source))
        }
    }
}

sealed interface LocalAccountScope {
    data object Guest : LocalAccountScope
    data class Account(val userId: UUID) : LocalAccountScope
}

data class ListeningEvent(val id: UUID, val trackId: UUID, val playedAt: Instant)
