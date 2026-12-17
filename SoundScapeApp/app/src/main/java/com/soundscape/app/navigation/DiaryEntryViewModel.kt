package com.soundscape.app.navigation

import androidx.lifecycle.ViewModel
import com.soundscape.app.core.data.diary.importDiaryImage
import androidx.lifecycle.viewModelScope
import com.soundscape.app.core.domain.model.DiaryEntry
import com.soundscape.app.core.domain.model.DiaryInput
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.repository.MusicDiary
import com.soundscape.app.core.domain.repository.PhotoGalleryReader
import com.soundscape.app.core.domain.repository.PhotoGalleryType
import com.soundscape.app.core.domain.repository.PlaybackController
import com.soundscape.app.core.domain.repository.ProfileRepository
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.TrackCatalog
import com.soundscape.app.presentation.diary.EntryDeletion
import com.soundscape.app.core.domain.usecase.validateDiary
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
    private val edits: com.soundscape.app.core.data.offline.EntryDrafts,
    val player: PlaybackController,
    val files: com.soundscape.app.core.data.diary.DiaryDraftPhotoStore,
    private val publisher: com.soundscape.app.core.data.offline.DraftPublisher,
) : ViewModel() {
    val account = session.accountId
    val identity = session.signInIdentity
    val offline = profile.offline.distinctUntilChanged()
    val deletion = MutableStateFlow(EntryDeletion.None)
    private var mutation: MutationIdentity? = null
    val edit = MutableStateFlow(DiaryEditStatus())
    private var bound: DiaryOwner? = null
    val read = MutableStateFlow<EntryRead?>(null)
    private var generation = 0

    fun owns(owner: DiaryOwner) = diaryOwner(account.value, identity.value) == owner && bound == owner

    fun bind(owner: DiaryOwner?) {
        if (bound == owner) return
        bound = owner
        generation++
        read.value = null
        mutation = null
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

    suspend fun loadEditor(owner: DiaryOwner, id: UUID) {
        val local = edits.read(owner.account, id)
        if (!owns(owner)) return
        if (local == null) load(owner, id, null) else read.value = EntryRead(local)
    }

    private fun canEdit(owner: DiaryOwner, entry: DiaryEntry): Boolean {
        val idle = !edit.value.busy && !edit.value.finished
        return idle && owns(owner) && entry.ownerId == owner.account && read.value?.entry == entry
    }

    fun attachPhoto(owner: DiaryOwner, entry: DiaryEntry, input: DiaryInput, uri: android.net.Uri) {
        if (!canEdit(owner, entry)) return
        edit.value = DiaryEditStatus(busy = true)
        viewModelScope.launch {
            val result = try {
                val id = files.importDiaryImage(uri)
                try {
                    if (!owns(owner)) return@launch
                    val path = "local-edit/${owner.account}/${entry.id}/$id"
                    val ref = com.soundscape.app.core.domain.model.MediaReference(path)
                    val updated = input.copy(photos = input.photos + ref)
                    edits.save(entry, updated, true)
                } finally {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { files.release(listOf(id)) }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                DomainResult.Failure(DomainError.Validation("photo", "invalid"))
            }
            val stored = edits.read(owner.account, entry.id)
            if (owns(owner)) {
                if (stored != null) read.value = EntryRead(stored)
                edit.value = DiaryEditStatus(error = (result as? DomainResult.Failure)?.error)
            }
        }
    }

    fun saveEdit(owner: DiaryOwner, entry: DiaryEntry, input: DiaryInput, local: Boolean) {
        if (!canEdit(owner, entry)) return
        val invalid = if (local) null else validateDiary(input) as? DomainResult.Failure
        if (invalid != null) {
            edit.value = DiaryEditStatus(error = invalid.error)
            return
        }
        edit.value = DiaryEditStatus(busy = true)
        viewModelScope.launch {
            val result = edits.save(entry, input, local, publisher)
            if (!owns(owner)) return@launch
            if (result is DomainResult.Failure) {
                val stored = edits.read(owner.account, entry.id)
                if (!owns(owner)) return@launch
                if (stored != null) read.value = EntryRead(stored)
                edit.value = DiaryEditStatus(error = result.error)
            } else edit.value = DiaryEditStatus(finished = true, local = local)
        }
    }

    fun delete(owner: DiaryOwner, entry: DiaryEntry, offline: Boolean) {
        if (!owns(owner) || read.value?.entry != entry || deletion.value == EntryDeletion.Busy) return
        val request = mutation?.takeIf { it.expectedRevision == entry.revision }
            ?: MutationIdentity(owner.account, entry.id, UUID.randomUUID(), entry.revision)
        mutation = request
        deletion.value = EntryDeletion.Busy
        viewModelScope.launch {
            val result = if (offline) DomainResult.Failure(DomainError.Network) else diary.delete(request)
            if (!owns(owner) || mutation != request) return@launch
            deletion.value = when {
                result is DomainResult.Failure -> EntryDeletion.Failed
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
