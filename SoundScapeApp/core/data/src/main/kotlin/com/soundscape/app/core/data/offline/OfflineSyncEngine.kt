package com.soundscape.app.core.data.offline

import com.soundscape.app.core.domain.model.ConflictChoice
import com.soundscape.app.core.domain.model.DiaryDraft
import com.soundscape.app.core.domain.model.DiaryDraftScope
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.LocalContentDraft
import com.soundscape.app.core.domain.model.SyncClaim
import com.soundscape.app.core.domain.model.SyncOperation
import com.soundscape.app.core.domain.model.SyncOperationState
import com.soundscape.app.core.data.flatMap
import com.soundscape.app.core.data.map
import com.soundscape.app.core.domain.repository.ProfileSession
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

private const val MAX_BATCH_SIZE = 32

/** Client-facing actions and bounded background delivery for one authenticated local account. */
class OfflineSyncEngine @Inject internal constructor(
    private val profile: ProfileSession,
    private val outbox: RoomSyncOutbox,
    private val remote: PreparedContentMutations,
    private val photos: QueuedContentPhotos,
) {
    /** Atomically seals a local editor revision and adds it to its owner's outbox. */
    suspend fun submit(draft: LocalContentDraft): DomainResult<SyncOperation> {
        val account = draft.scope as? LocalAccountScope.Account ?: return unauthorized()
        return if (active(account.userId)) outbox.submission.submit(draft) else unauthorized()
    }

    /** Adds a diary draft and freezes its existing app-private photo files until a decision. */
    suspend fun submitDiary(draft: DiaryDraft): DomainResult<SyncOperation> {
        val account = draft.scope as? DiaryDraftScope.Account ?: return unauthorized()
        return if (active(account.id)) outbox.submission.submitDiary(draft) else unauthorized()
    }

    /** Returns the stored version for comparison, refreshing it explicitly if the read previously failed. */
    suspend fun conflictVersion(operation: SyncOperation): DomainResult<String> = when {
        !active(operation.accountId) -> unauthorized()
        operation.state !is SyncOperationState.Conflict -> invalidOperation()
        else -> outbox.conflict(operation)?.let { DomainResult.Success(it.payload) }
            ?: remote.serverVersion(operation).flatMap { version ->
                outbox.saveConflict(operation, version).map { version.payload }
            }
    }

    /** Applies the explicit revision choice for an operation belonging to the current account. */
    suspend fun resolve(operation: SyncOperation, choice: ConflictChoice): DomainResult<Unit> =
        if (active(operation.accountId)) outbox.resolve(operation, choice) else unauthorized()

    /** Requests the existing user-side cleanup of detached server media. */
    suspend fun cleanupAttachments(account: UUID): DomainResult<Int> =
        if (active(account)) photos.cleanup(account) else unauthorized()

    /** Drains eligible operations and reports the next due retry or lease expiry as epoch milliseconds. */
    suspend fun drain(accountId: UUID): DomainResult<Long?> {
        profile.restore()
        var step: DomainResult<Boolean> = DomainResult.Success(true)
        var remaining = MAX_BATCH_SIZE
        while (remaining > 0 && step == DomainResult.Success(true) && active(accountId)) {
            step = drainOne(accountId)
            remaining -= 1
        }
        return when {
            step is DomainResult.Failure -> step
            !active(accountId) -> DomainResult.Success(null)
            else -> offlineStorage { outbox.delivery.nextWake(accountId) }
        }
    }

    private suspend fun drainOne(account: UUID): DomainResult<Boolean> = outbox.claim(account).flatMap { claim ->
        if (claim == null) DomainResult.Success(false) else deliver(claim).map { true }
    }

    private suspend fun deliver(claim: SyncClaim): DomainResult<Unit> {
        val operation = claim.operation
        return try {
            val delivery = prepared(claim).flatMap { request ->
                if (active(operation.accountId)) remote.send(operation, request) else unauthorized()
            }
            val version = if (delivery is DomainResult.Failure && delivery.error is DomainError.RevisionMismatch) {
                (remote.serverVersion(operation) as? DomainResult.Success)?.value
            } else null
            val appliedRevision = (delivery as? DomainResult.Success)?.value
            outbox.delivery.finishWithRemote(claim, delivery.map {}, version, appliedRevision)
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) { outbox.delivery.abandon(claim) }
            throw cancelled
        } catch (_: Exception) {
            outbox.finish(claim, DomainResult.Failure(DomainError.Unexpected))
        }
    }

    private suspend fun prepared(claim: SyncClaim): DomainResult<String> =
        outbox.delivery.prepared(claim).flatMap { stored ->
            if (stored != null) DomainResult.Success(stored)
            else photos.prepare(claim).flatMap { operation ->
                remote.prepare(operation).flatMap { outbox.delivery.persistPrepared(claim, it) }
            }
        }

    private fun active(account: UUID) = profile.accountId.value == account

    private fun unauthorized() = DomainResult.Failure(DomainError.Unauthenticated)
}
