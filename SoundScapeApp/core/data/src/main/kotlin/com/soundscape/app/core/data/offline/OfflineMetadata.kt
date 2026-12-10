package com.soundscape.app.core.data.offline

import com.soundscape.app.core.data.SupabaseProfileSession
import com.soundscape.app.core.database.OfflineMetadataEntity
import com.soundscape.app.core.database.SoundScapeDatabase
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import java.time.Clock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/** Offline content reads partitioned by their owner or anonymous request context. */
@Singleton
class OfflineMetadata @Inject constructor(
    database: SoundScapeDatabase,
    private val session: SupabaseProfileSession,
    private val json: Json,
    private val clock: Clock,
) {
    private val dao = database.offlineMetadataDao()
    private val commits = Mutex()
    private var generation = 0L

    internal suspend fun <T> read(
        kind: String,
        address: String,
        serializer: KSerializer<T>,
        retained: (T, UUID?) -> T?,
        fetch: suspend () -> DomainResult<T>,
    ): RetainedRead<T> {
        session.restore()
        val account = session.accountId.value
        val signIn = session.signInIdentity.value
        val scope = account?.toString() ?: "guest"
        val start = commits.withLock { generation }
        val response = fetch()
        return commits.withLock {
            if (signIn != session.signInIdentity.value || account != session.accountId.value) {
                return@withLock RetainedRead(DomainResult.Failure(DomainError.Unauthenticated))
            }
            when (response) {
                is DomainResult.Success -> {
                    val allowed = retained(response.value, account)
                    if (generation == start && allowed != null) offlineStorage {
                        dao.put(OfflineMetadataEntity(scope, kind, address,
                            json.encodeToString(serializer, allowed), clock.millis()))
                    }
                    if (allowed == null) {
                        invalidateRetainedKind(kind)
                    }
                    RetainedRead(response)
                }
                is DomainResult.Failure -> onFailure(response, scope, kind, address, serializer)
            }
        }
    }

    private suspend fun <T> onFailure(
        result: DomainResult.Failure,
        scope: String,
        kind: String,
        address: String,
        serializer: KSerializer<T>,
    ): RetainedRead<T> = when (result.error) {
        DomainError.Forbidden, DomainError.NotFound -> {
            invalidateRetainedKind(kind)
            RetainedRead(result)
        }
        DomainError.Network, DomainError.Timeout, DomainError.Server, is DomainError.RateLimited -> {
            val cached = offlineStorage {
                dao.get(scope, kind, address)?.let { json.decodeFromString(serializer, it.payload) }
            }
            val content = (cached as? DomainResult.Success)?.value
            if (content == null) RetainedRead(result) else RetainedRead(DomainResult.Success(content), result)
        }
        else -> RetainedRead(result)
    }

    internal suspend fun invalidate(kind: String) = commits.withLock { invalidateRetainedKind(kind) }

    private suspend fun invalidateRetainedKind(kind: String) {
        generation += 1
        offlineStorage {
            dao.invalidateKind(kind)
            if (kind == "PLAYLIST") dao.invalidateKind("COLLECTION")
        }
    }

    internal suspend fun deleteAccount(account: UUID) = commits.withLock {
        generation += 1
        offlineStorage { dao.deleteScope(account.toString()) }
    }
}

internal fun safeMediaPath(value: String?) = value?.takeIf(::safeLocalPath)

internal fun canRetain(owner: String, visibility: String, account: UUID?) =
    visibility == "PUBLIC" || (account != null && owner == account.toString() &&
        visibility in setOf("PRIVATE", "UNLISTED"))

internal data class RetainedRead<out T>(
    val result: DomainResult<T>,
    val retainedAfter: DomainResult.Failure? = null,
)

internal suspend fun <T> OfflineMetadata?.retainedRead(
    kind: String,
    address: String,
    serializer: KSerializer<T>,
    retained: (T, UUID?) -> T?,
    fetch: suspend () -> DomainResult<T>,
): DomainResult<T> = this?.read(kind, address, serializer, retained, fetch)?.result ?: fetch()

internal suspend fun <T> DomainResult<T>.invalidateOnSuccess(cache: OfflineMetadata?, kind: String): DomainResult<T> {
    if (this is DomainResult.Success) cache?.invalidate(kind)
    return this
}
