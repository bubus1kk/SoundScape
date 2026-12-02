package com.soundscape.app.core.data.offline

import com.soundscape.app.core.database.SyncOperationEntity
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.SessionFailure
import com.soundscape.app.core.domain.model.SyncOperationState
import java.util.UUID
import kotlin.time.Duration

private const val FIRST_RETRY_MS = 30_000L
private const val MAX_BACKOFF_SHIFT = 7

/** Server content and revision fetched under the owner after a conflict response. */
internal data class RemoteConflictVersion(val revision: Long, val payload: String)

internal fun SyncOperationEntity.withResult(
    result: DomainResult<Unit>,
    remote: RemoteConflictVersion?,
    now: Long,
): SyncOperationEntity {
    val cleared = copy(attemptId = null, nextRunAt = 0)
    if (result is DomainResult.Success) return cleared.copy(status = COMPLETED, error = null)
    val failure = (result as DomainResult.Failure).error
    val classified = (operation().fail(failure) as DomainResult.Success).value.state
    return when (classified) {
        is SyncOperationState.Conflict -> cleared.copy(status = CONFLICT, actualRevision = remote?.revision
            ?: classified.conflict.actual, serverPayload = remote?.payload)
        is SyncOperationState.Retryable -> cleared.copy(status = RETRY, error = failure.code(),
            nextRunAt = now + delayMs(failure))
        else -> cleared.copy(status = REJECTED, error = failure.code())
    }
}

private fun SyncOperationEntity.delayMs(error: DomainError): Long {
    val requested: Duration? = when (error) {
        is DomainError.RateLimited -> error.retryAfter
        is DomainError.SourceUnavailable -> error.retryAfter
        else -> null
    }
    val backoff = FIRST_RETRY_MS shl (attemptCount - 1).coerceIn(0, MAX_BACKOFF_SHIFT)
    return maxOf(backoff, requested?.takeIf { it.isFinite() }?.inWholeMilliseconds ?: 0)
        .coerceAtMost(Long.MAX_VALUE / 2)
}

internal fun SyncOperationEntity.storedError(): DomainError = when (error) {
    "network" -> DomainError.Network
    "timeout" -> DomainError.Timeout
    "throttled" -> DomainError.RateLimited()
    "server" -> DomainError.Server
    "source" -> DomainError.SourceUnavailable()
    "session" -> DomainError.SessionUnavailable(SessionFailure.MISSING)
    "auth" -> DomainError.Unauthenticated
    "forbidden" -> DomainError.Forbidden
    "missing" -> DomainError.NotFound
    "idempotency" -> DomainError.IdempotencyConflict(UUID.fromString(operationKey))
    "invalid" -> DomainError.Validation("mutation", "invalid")
    else -> DomainError.Unexpected
}

private fun DomainError.code(): String = when (this) {
    DomainError.Network -> "network"
    DomainError.Timeout -> "timeout"
    is DomainError.RateLimited -> "throttled"
    DomainError.Server -> "server"
    is DomainError.SourceUnavailable -> "source"
    is DomainError.SessionUnavailable -> "session"
    DomainError.Unauthenticated -> "auth"
    DomainError.Forbidden -> "forbidden"
    DomainError.NotFound -> "missing"
    is DomainError.IdempotencyConflict -> "idempotency"
    is DomainError.Validation -> "invalid"
    else -> "unexpected"
}
