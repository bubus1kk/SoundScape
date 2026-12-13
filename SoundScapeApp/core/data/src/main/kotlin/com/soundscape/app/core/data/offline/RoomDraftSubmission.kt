package com.soundscape.app.core.data.offline

import com.soundscape.app.core.data.diary.toDomain
import com.soundscape.app.core.data.flatMap
import com.soundscape.app.core.database.SoundScapeDatabase
import com.soundscape.app.core.domain.model.DiaryDraft
import com.soundscape.app.core.domain.model.DiaryDraftScope
import com.soundscape.app.core.domain.model.DiaryInput
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.LocalContentDraft
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.OfflineEdit
import com.soundscape.app.core.domain.model.SyncOperation
import com.soundscape.app.core.domain.usecase.validateForSync
import com.soundscape.app.core.domain.usecase.validatedInput
import java.util.UUID

/** Freezes an editor revision and adds the corresponding operation within one transaction. */
internal class RoomDraftSubmission(private val database: SoundScapeDatabase) {
    private val diary = database.diaryDraftDao()
    private val drafts = database.offlineDraftDao()
    private val operations = database.syncOperationDao()

    suspend fun submitDiary(draft: DiaryDraft): DomainResult<SyncOperation> {
        val scope = draft.scope as? DiaryDraftScope.Account ?: return unauthorizedDraft()
        return diaryOperation(draft, scope.id).flatMap { operation ->
            val row = operation.row()
            database.syncTransaction {
                val stored = diary.snapshot(row.accountId, row.objectId)?.toDomain()
                if (stored != draft || draft.queuedOperation != null) return@syncTransaction staleDraft()
                check(diary.markQueued(row.accountId, row.objectId, draft.revision, row.operationKey) == 1)
                operations.insertWithDependencies(row, operation.edit)
                DomainResult.Success(operation)
            }
        }
    }

    suspend fun submit(draft: LocalContentDraft): DomainResult<SyncOperation> {
        val scope = draft.scope as? LocalAccountScope.Account ?: return unauthorizedDraft()
        return proposedEdit(draft).flatMap { edit ->
            newOperation(scope.userId, draft.id, draft.basedOnServerRevision, edit).flatMap { operation ->
                persistDraft(draft, operation)
            }
        }
    }

    private suspend fun persistDraft(draft: LocalContentDraft, operation: SyncOperation) = database.syncTransaction {
        val row = operation.row()
        val stored = drafts.get(row.accountId, row.objectId)
        if (stored?.revision != draft.revision || stored.syncKey != null) return@syncTransaction staleDraft()
        if (stored.payload.decodeLocalPayload() != draft.input.payload()) return@syncTransaction staleDraft()
        check(drafts.markQueued(row.accountId, row.objectId, stored.revision, row.operationKey) == 1)
        operations.insertWithDependencies(row, operation.edit)
        DomainResult.Success(operation)
    }

    private fun diaryOperation(draft: DiaryDraft, owner: UUID): DomainResult<SyncOperation> {
        val date = draft.input.eventDate ?: return DomainResult.Failure(DomainError.Validation("date", "required"))
        val edit = draft.input.run {
            val attachments = photos.map { MediaReference("$DIARY_ATTACHMENT_PREFIX${it.id}") }
            OfflineEdit.Diary(DiaryInput(title, date, trackIds, visibility, attachments,
                locationName, coordinates, musicPinId, body))
        }
        return newOperation(owner, draft.id, draft.basedOnServerRevision, edit)
    }

    private fun proposedEdit(draft: LocalContentDraft): DomainResult<OfflineEdit> = try {
        val payload = draft.input.payload()
        if (payload is LocalContentPayload.Pin) {
            payload.draft().validatedInput().flatMap { DomainResult.Success(OfflineEdit.Pin(it)) }
        } else {
            DomainResult.Success(payload.toEdit())
        }
    } catch (_: IllegalArgumentException) {
        invalidDraft()
    } catch (_: IllegalStateException) {
        invalidDraft()
    }

    private fun newOperation(owner: UUID, id: UUID, serverRevision: Long?, edit: OfflineEdit) =
        edit.validateForSync().flatMap {
            DomainResult.Success(SyncOperation(MutationIdentity(owner, id, UUID.randomUUID(), serverRevision), edit))
        }
}

private fun unauthorizedDraft() = DomainResult.Failure(DomainError.Unauthenticated)
private fun staleDraft() = DomainResult.Failure(DomainError.VersionConflict)
private fun invalidDraft() = DomainResult.Failure(DomainError.Validation("draft", "incomplete"))
