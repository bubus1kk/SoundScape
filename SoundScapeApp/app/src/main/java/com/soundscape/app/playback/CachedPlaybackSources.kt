package com.soundscape.app.playback

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.core.domain.repository.PlaybackSourceResolver
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.network.ConnectivityChecker
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException

/** Keeps cache-only playback independent of the lifetime of a remote stream URL. */
@OptIn(UnstableApi::class)
internal class CachedPlaybackSources(
    private val remote: PlaybackSourceResolver,
    private val profile: ProfileSession,
    private val cache: PlaybackAudioCache,
    private val connectivity: ConnectivityChecker,
) : PlaybackSourceResolver {
    private data class Approval(val session: UUID?, val key: String, val until: Instant)
    private var lastApproval: Approval? = null

    override suspend fun resolve(trackId: UUID): DomainResult<PlaybackSource> {
        val owner = profile.accountId.value
        val identity = profile.signInIdentity.value
        val local = optionalStorage { cache.offlineSource(trackId, owner) }
        val result = when {
            profile.signInIdentity.value != identity -> DomainResult.Failure(DomainError.Unauthenticated)
            connectivity.isOffline() -> DomainResult.Failure(DomainError.Network)
            local != null && fresh(local, owner, identity) -> DomainResult.Success(local)
            else -> remote.resolve(trackId).also { remember(it, owner, identity) }
        }
        if (profile.signInIdentity.value != identity) return DomainResult.Failure(DomainError.Unauthenticated)
        cache.reviewResult(trackId, owner, result)
        val error = (result as? DomainResult.Failure)?.error
        val disconnected = error == DomainError.Network || error == DomainError.Timeout
        return if (disconnected && local != null) DomainResult.Success(local) else result
    }

    private fun fresh(local: PlaybackSource.InApp, owner: UUID?, session: UUID?): Boolean {
        val approval = lastApproval ?: return false
        return approval.session == session && approval.key == cache.key(local, owner) &&
            Instant.now().isBefore(approval.until)
    }

    private fun remember(result: DomainResult<PlaybackSource>, owner: UUID?, session: UUID?) {
        val source = (result as? DomainResult.Success)?.value as? PlaybackSource.InApp
        val key = source?.let { cache.key(it, owner) }
        val until = source?.expiresAt
        lastApproval = if (key != null && until != null) Approval(session, key, until) else null
    }
}

@OptIn(UnstableApi::class)
internal suspend fun PlaybackAudioCache.reviewResult(
    track: UUID, owner: UUID?, result: DomainResult<PlaybackSource>,
) {
    optionalStorage {
        when (result) {
            is DomainResult.Success -> reviewSource(result.value, owner)
            is DomainResult.Failure -> if (result.error in listOf(DomainError.NotFound, DomainError.Forbidden)) {
                revoke(track, owner)
            }
        }
    }
}

internal suspend fun <T> optionalStorage(action: suspend () -> T): T? = try {
    action()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    null
}
