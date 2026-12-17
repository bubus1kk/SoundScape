package com.soundscape.app.core.domain.model

import java.time.Instant
import java.util.UUID

enum class ShareKind { PLAYLIST, MUSIC_PIN, TRAVEL_EVENT, JOURNEY, PROFILE }

data class ShareTarget(val kind: ShareKind, val id: UUID)

data class ShareMetadata(val id: UUID, val target: ShareTarget, val expiresAt: Instant?) {
    fun isExpired(now: Instant): Boolean = expiresAt?.let { !now.isBefore(it) } ?: false
}

class CreatedShare(val metadata: ShareMetadata, val routePath: String)

sealed interface ShareLookup {
    class Token(val value: String) : ShareLookup
    class Target(val target: ShareTarget, val token: String? = null) : ShareLookup
}

data class OpenedShare(val target: ShareTarget, val title: String, val routePath: String)

data class SharedPlaylist(val id: UUID, val title: String, val description: String?, val trackIds: List<UUID>)

fun Visibility.allowsRead(isOwner: Boolean = false, hasAuthorizedLink: Boolean = false): Boolean =
    isOwner || this == Visibility.PUBLIC || (this == Visibility.UNLISTED && hasAuthorizedLink)
