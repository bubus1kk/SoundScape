package com.soundscape.app.core.data.offline

import com.soundscape.app.core.database.SoundScapeDatabase
import com.soundscape.app.core.database.SyncOperationEntity
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.SyncClaim
import java.time.Clock
import java.util.UUID
import kotlinx.serialization.json.Json

/** Persists attempt-owned transport state without exposing it through the Domain port. */
internal class RoomSyncDelivery(private val database: SoundScapeDatabase, private val clock: Clock) {
    private val dao = database.syncOperationDao()

    suspend fun finishWithRemote(
        claim: SyncClaim,
        result: DomainResult<Unit>,
        remoteVersion: RemoteConflictVersion?,
        appliedRevision: Long?,
    ): DomainResult<Unit> = claimedWrite(claim) { row ->
        if (result is DomainResult.Success) {
            database.updateDraftLink(row, null, appliedRevision, markSynced = appliedRevision != null)
        }
        dao.update(row.withResult(result, remoteVersion, clock.millis()))
        DomainResult.Success(Unit)
    }

    suspend fun prepared(claim: SyncClaim): DomainResult<String?> = claimedWrite(claim) {
        DomainResult.Success(it.preparedPayload)
    }

    suspend fun persistPrepared(claim: SyncClaim, payload: String): DomainResult<String> = claimedWrite(claim) { row ->
        val prepared = row.preparedPayload ?: payload
        if (row.preparedPayload == null) dao.update(row.copy(preparedPayload = prepared))
        DomainResult.Success(prepared)
    }

    suspend fun uploaded(claim: SyncClaim): DomainResult<Map<String, String>> = claimedWrite(claim) {
        DomainResult.Success(it.uploads())
    }

    suspend fun recordUpload(claim: SyncClaim, attachment: UUID, path: String): DomainResult<String> =
        claimedWrite(claim) { row ->
            val uploads = row.uploads()
            val key = attachment.toString()
            val previous = uploads[key]
            if (previous == null) dao.update(row.copy(uploadedMedia = Json.encodeToString(uploads + (key to path))))
            DomainResult.Success(previous ?: path)
        }

    suspend fun abandon(claim: SyncClaim): DomainResult<Unit> = claimedWrite(claim) { row ->
        dao.update(row.copy(status = PENDING, attemptId = null, nextRunAt = 0))
        DomainResult.Success(Unit)
    }

    suspend fun nextWake(accountId: UUID): Long? = dao.nextWake(accountId.toString())

    suspend fun pinPhotoName(account: UUID, pin: UUID, attachment: UUID): String? =
        database.offlineDraftPhotosDao().photos(account.toString(), pin.toString())
            .firstOrNull { it.photoId == attachment.toString() }?.fileName

    suspend fun diaryPhotoName(account: UUID, diary: UUID, attachment: UUID): String? =
        database.diaryDraftDao().photos(account.toString(), diary.toString())
            .firstOrNull { it.photoId == attachment.toString() }?.fileName


    private suspend fun <T> claimedWrite(claim: SyncClaim, action: suspend (SyncOperationEntity) -> DomainResult<T>) =
        database.syncTransaction {
            val identity = claim.operation.identity
            val row = dao.get(identity.accountId.toString(), identity.idempotencyKey.toString())
            if (row == null || row.status != RUNNING || row.attemptId != claim.attemptId.toString()) invalidOperation()
            else action(row)
        }
}

private fun SyncOperationEntity.uploads(): Map<String, String> =
    uploadedMedia?.let { Json.decodeFromString<Map<String, String>>(it) }.orEmpty()

