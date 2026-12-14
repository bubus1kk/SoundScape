package com.soundscape.app.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.soundscape.app.core.domain.model.DiaryEntry
import com.soundscape.app.core.domain.model.DiaryInput
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.OfflineEdit
import com.soundscape.app.core.domain.model.ShareKind
import com.soundscape.app.core.domain.model.SyncOperation
import com.soundscape.app.core.domain.repository.MusicDiary
import com.soundscape.app.core.domain.repository.PhotoGalleryReader
import com.soundscape.app.core.domain.repository.PhotoGalleryType
import com.soundscape.app.core.domain.repository.PlaybackController
import com.soundscape.app.core.domain.repository.ProfileRepository
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.SyncOutbox
import com.soundscape.app.core.domain.repository.SyncRequester
import com.soundscape.app.core.domain.repository.TrackCatalog
import com.soundscape.app.presentation.diary.EntryDeletion
import com.soundscape.app.core.domain.usecase.validateForSync
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal data class EntryRead(val entry: DiaryEntry? = null, val error: DomainError? = null)

internal fun entryResult(owner: DiaryOwner, id: UUID, cached: DiaryEntry?,
    result: DomainResult<DiaryEntry>): EntryRead {
    fun DiaryEntry.matches() = ownerId == owner.account && this.id == id
    return when (result) {
        is DomainResult.Success -> if (result.value.matches()) EntryRead(result.value)
            else EntryRead(error = DomainError.Forbidden)
        is DomainResult.Failure -> {
            val denied = result.error.blocksDiary() || result.error == DomainError.NotFound
            EntryRead(cached?.takeIf { !denied && it.matches() }, result.error)
        }
    }
}

@HiltViewModel
internal class DiaryEntryViewModel @Inject constructor(
    session: ProfileSession,
    profile: ProfileRepository,
    private val diary: MusicDiary,
    private val gallery: PhotoGalleryReader,
    private val catalog: TrackCatalog,
    private val outbox: SyncOutbox,
    private val sync: SyncRequester,
    val player: PlaybackController,
) : ViewModel() {
    val account = session.accountId
    val identity = session.signInIdentity
    val offline = profile.offline.distinctUntilChanged()
    val deletion = MutableStateFlow(EntryDeletion.None)
    private var mutation: MutationIdentity? = null
    private var editRequest: SyncOperation? = null
    val edit = MutableStateFlow(DiaryEditStatus())
    private var bound: DiaryOwner? = null
    val read = MutableStateFlow<EntryRead?>(null)
    private var generation = 0

    @OptIn(ExperimentalCoroutinesApi::class)
    val operations = combine(account, identity, ::diaryOwner).flatMapLatest { owner ->
        if (owner == null) flowOf(emptyList()) else outbox.observe(owner.account).map { list ->
            list.filter { it.isDiaryChange() }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun owns(owner: DiaryOwner) = diaryOwner(account.value, identity.value) == owner && bound == owner

    fun bind(owner: DiaryOwner?) {
        if (bound == owner) return
        bound = owner
        generation++
        read.value = null
        mutation = null
        editRequest = null
        edit.value = DiaryEditStatus()
        deletion.value = EntryDeletion.None
    }

    suspend fun load(owner: DiaryOwner, id: UUID, cached: DiaryEntry?) {
        if (!owns(owner)) return
        val ticket = ++generation
        val previous = read.value?.entry ?: cached.takeIf { read.value == null }
        val result = diary.get(id)
        if (owns(owner) && generation == ticket) read.value = entryResult(owner, id, previous, result)
    }

    suspend fun photos(owner: DiaryOwner, id: UUID) = if (owns(owner)) {
        (gallery.read(PhotoGalleryType.EVENT, id) as? DomainResult.Success)?.value?.takeIf { owns(owner) }
    } else null

    suspend fun track(owner: DiaryOwner, id: UUID) = if (owns(owner)) {
        (catalog.getTrack(id) as? DomainResult.Success)?.value?.takeIf { owns(owner) && it.id == id }
    } else null

    private suspend fun queueDeletion(owner: DiaryOwner, request: MutationIdentity): DomainResult<SyncOperation> {
        val queued = outbox.enqueue(SyncOperation(request, OfflineEdit.Delete(ShareKind.TRAVEL_EVENT)))
        if (queued is DomainResult.Success && owns(owner)) sync.requestSync()
        return queued
    }

    private fun canEdit(owner: DiaryOwner, entry: DiaryEntry): Boolean {
        val idle = !edit.value.busy && !edit.value.finished
        return idle && owns(owner) && read.value?.entry == entry
    }

    fun saveEdit(owner: DiaryOwner, entry: DiaryEntry, input: DiaryInput, offline: Boolean) {
        if (!canEdit(owner, entry)) return
        val change = OfflineEdit.Diary(input)
        val invalid = change.validateForSync() as? DomainResult.Failure
        if (invalid != null || operations.value.any { it.identity.objectId == entry.id }) {
            edit.value = DiaryEditStatus(error = invalid?.error ?: DomainError.VersionConflict)
            return
        }
        val operation = editRequest?.takeIf { it.edit == change && it.identity.expectedRevision == entry.revision }
            ?: SyncOperation(MutationIdentity(owner.account, entry.id, UUID.randomUUID(), entry.revision), change)
        editRequest = operation
        edit.value = DiaryEditStatus(busy = true)
        viewModelScope.launch {
            val result = if (offline) outbox.enqueue(operation) else diary.save(operation.identity, input)
            if (!owns(owner) || editRequest != operation) return@launch
            edit.value = when (result) {
                is DomainResult.Success -> DiaryEditStatus(finished = true, queued = offline)
                is DomainResult.Failure -> DiaryEditStatus(error = result.error)
            }
            if (offline && result is DomainResult.Success) sync.requestSync()
        }
    }

    fun delete(owner: DiaryOwner, entry: DiaryEntry, offline: Boolean) {
        if (!owns(owner) || read.value?.entry != entry || deletion.value == EntryDeletion.Busy) return
        val request = mutation?.takeIf { it.expectedRevision == entry.revision }
            ?: MutationIdentity(owner.account, entry.id, UUID.randomUUID(), entry.revision)
        mutation = request
        deletion.value = EntryDeletion.Busy
        viewModelScope.launch {
            val result = if (offline) queueDeletion(owner, request) else diary.delete(request)
            if (!owns(owner) || mutation != request) return@launch
            deletion.value = when {
                result is DomainResult.Failure -> EntryDeletion.Failed
                offline -> EntryDeletion.Pending
                else -> EntryDeletion.Done
            }
            if (result is DomainResult.Failure) {
                load(owner, entry.id, null)
                if (owns(owner) && read.value?.entry?.revision != entry.revision) {
                    deletion.value = EntryDeletion.None
                }
            }
        }
    }
}
