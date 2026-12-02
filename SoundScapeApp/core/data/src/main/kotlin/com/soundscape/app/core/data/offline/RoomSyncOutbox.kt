package com.soundscape.app.core.data.offline

import androidx.room.withTransaction
import com.soundscape.app.core.database.SoundScapeDatabase
import com.soundscape.app.core.database.SyncOperationEntity
import com.soundscape.app.core.domain.model.ConflictChoice
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.SyncClaim
import com.soundscape.app.core.domain.model.SyncOperation
import com.soundscape.app.core.domain.model.SyncOperationState
import com.soundscape.app.core.domain.model.checkReplay
import com.soundscape.app.core.data.flatMap
import java.time.Clock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.map

/** Coordinates revisioned Room writes using a lease and claim token per attempt. */
@Singleton
internal class RoomSyncOutbox @Inject constructor(
    private val database: SoundScapeDatabase,
    private val clock: Clock,
) : com.soundscape.app.core.domain.repository.SyncOutbox {
    private val dao = database.syncOperationDao()
    private val drafts = database.offlineDraftDao()
    private val diary = database.diaryDraftDao()
    val delivery = RoomSyncDelivery(database, clock)
    val submission = RoomDraftSubmission(database)

    override fun observe(accountId: UUID) = dao.observe(accountId.toString()).map { rows ->
        rows.filterNot { it.status == COMPLETED }.map { it.operation() }
    }


    override suspend fun enqueue(operation: SyncOperation): DomainResult<SyncOperation> {
        if (operation.state != SyncOperationState.Pending) return invalidOperation()
        return operation.encodeRow().flatMap { row ->
            database.syncTransaction {
                val previous = dao.get(row.accountId, row.operationKey)
                if (previous == null) {
                    dao.insertWithDependencies(row, operation.edit)
                    DomainResult.Success(operation)
                } else {
                    val stored = previous.operation()
                    stored.checkReplay(operation).flatMap { DomainResult.Success(stored) }
                }
            }
        }
    }

    override suspend fun claim(accountId: UUID): DomainResult<SyncClaim?> = database.syncTransaction {
        val now = clock.millis()
        val row = dao.eligible(accountId.toString(), now)
        if (row == null) DomainResult.Success(null)
        else {
            val attempt = UUID.randomUUID()
            val started = row.copy(status = RUNNING, attemptId = attempt.toString(),
                attemptCount = row.attemptCount + 1, nextRunAt = now + CLAIM_LEASE_MS, error = null)
            dao.update(started)
            DomainResult.Success(SyncClaim(attempt, started.operation()))
        }
    }

    override suspend fun finish(claimed: SyncClaim, result: DomainResult<Unit>): DomainResult<Unit> =
        delivery.finishWithRemote(claimed, result, null, null)

    override suspend fun resolve(conflicted: SyncOperation, choice: ConflictChoice): DomainResult<Unit> =
        database.syncTransaction {
        val identity = conflicted.identity
        val row = dao.get(identity.accountId.toString(), identity.idempotencyKey.toString())
        if (row?.status != CONFLICT || row.operation() != conflicted) return@syncTransaction invalidOperation()
        if (row.serverPayload == null || row.actualRevision == null) return@syncTransaction invalidOperation()
        if (choice is ConflictChoice.KeepLocal && choice.remoteRevision != row.actualRevision) {
            return@syncTransaction invalidOperation()
        }
        when (val decision = conflicted.resolve(choice)) {
            is DomainResult.Failure -> decision
            is DomainResult.Success -> applyDecision(row, decision.value)
        }
    }

    private suspend fun applyDecision(row: SyncOperationEntity, replacement: SyncOperation?): DomainResult<Unit> {
        if (replacement == null) {
            if (row.kind == "TRAVEL_EVENT") diary.discardSubmitted(row.accountId, row.objectId, row.operationKey)
            else drafts.discardSubmitted(row.accountId, row.objectId, row.operationKey, row.payload)
            database.updateDraftLink(row, null, row.actualRevision)
            dao.update(row.copy(status = COMPLETED))
        } else {
            val newKey = replacement.identity.idempotencyKey.toString()
            if (dao.get(row.accountId, newKey) != null) {
                return DomainResult.Failure(DomainError.IdempotencyConflict(replacement.identity.idempotencyKey))
            }
            // Preserve the object order: a rebase takes the predecessor's position.
            dao.update(row.copy(operationKey = newKey, expectedRevision = replacement.identity.expectedRevision,
                status = PENDING, preparedPayload = null, serverPayload = null, actualRevision = null,
                attemptCount = 0, nextRunAt = 0, error = null))
            dao.insert(row.copy(sequence = 0, status = COMPLETED))
            database.updateDraftLink(row, newKey, replacement.identity.expectedRevision)
        }
        return DomainResult.Success(Unit)
    }

    suspend fun conflict(operation: SyncOperation): RemoteConflictVersion? {
        val row = dao.get(operation.accountId.toString(), operation.identity.idempotencyKey.toString())
        return row?.takeIf { it.status == CONFLICT }?.let {
            val revision = it.actualRevision
            val payload = it.serverPayload
            if (revision != null && payload != null) RemoteConflictVersion(revision, payload) else null
        }
    }

    suspend fun saveConflict(operation: SyncOperation, version: RemoteConflictVersion): DomainResult<Unit> =
        database.syncTransaction {
        val row = dao.get(operation.accountId.toString(), operation.identity.idempotencyKey.toString())
        if (row?.status != CONFLICT) return@syncTransaction invalidOperation()
        dao.update(row.copy(actualRevision = version.revision, serverPayload = version.payload))
        DomainResult.Success(Unit)
    }

}

internal fun invalidOperation() = DomainResult.Failure(DomainError.Validation("state", "stale_operation"))

private fun SyncOperation.encodeRow(): DomainResult<SyncOperationEntity> = try {
    DomainResult.Success(row())
} catch (_: IllegalArgumentException) {
    DomainResult.Failure(DomainError.Validation("attachment", "invalid_storage_path"))
}

internal fun SyncOperation.row(): SyncOperationEntity {
    val payload = edit.payload()
    return SyncOperationEntity(accountId = accountId.toString(), operationKey = identity.idempotencyKey.toString(),
        objectId = identity.objectId.toString(), kind = payload.kind.name, payload = payload.encode(),
        expectedRevision = identity.expectedRevision)
}

internal fun SyncOperationEntity.operation() = SyncOperation(
    MutationIdentity(UUID.fromString(accountId), UUID.fromString(objectId), UUID.fromString(operationKey),
        expectedRevision),
    payload.decodeLocalPayload().toEdit(),
    when (status) {
        RUNNING -> SyncOperationState.Running
        RETRY -> SyncOperationState.Retryable(storedError())
        REJECTED -> SyncOperationState.Rejected(storedError())
        CONFLICT -> SyncOperationState.Conflict(DomainError.RevisionMismatch(expectedRevision, actualRevision))
        else -> SyncOperationState.Pending
    },
)

internal const val PENDING = "pending"
internal const val RUNNING = "running"
internal const val RETRY = "retry"
internal const val REJECTED = "rejected"
internal const val CONFLICT = "conflict"
internal const val COMPLETED = "completed"
private const val CLAIM_LEASE_MS = 15 * 60 * 1_000L

internal suspend fun <T> SoundScapeDatabase.syncTransaction(action: suspend () -> DomainResult<T>): DomainResult<T> =
    offlineStorage { withTransaction { action() } }.flatMap { it }

internal suspend fun SoundScapeDatabase.updateDraftLink(
    row: SyncOperationEntity, newKey: String?, revision: Long?, markSynced: Boolean = false,
) {
    if (row.kind == "TRAVEL_EVENT") {
        diaryDraftDao().updateQueueLink(row.accountId, row.objectId, row.operationKey, newKey, revision)
    } else {
        offlineDraftDao().updateQueueLink(row.accountId, row.objectId, row.operationKey, newKey, revision, markSynced)
    }
}
