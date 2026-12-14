package com.soundscape.app.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.soundscape.app.core.domain.model.DiaryDraft
import com.soundscape.app.core.domain.model.DiaryDraftScope
import com.soundscape.app.core.domain.model.DiaryEntry
import com.soundscape.app.core.domain.model.DiaryQuery
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.OfflineEdit
import com.soundscape.app.core.domain.model.SyncOperation
import com.soundscape.app.core.domain.repository.DiaryDraftRepository
import com.soundscape.app.core.domain.repository.MusicDiary
import com.soundscape.app.core.domain.repository.ProfileRepository
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.SyncOutbox
import com.soundscape.app.core.domain.repository.PhotoGalleryReader
import com.soundscape.app.core.domain.repository.PhotoGalleryType
import com.soundscape.app.core.domain.repository.TrackMetadataReader
import com.soundscape.app.core.data.diary.DiaryDraftPhotoStore
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

internal data class DiaryOwner(val account: UUID, val session: UUID)

internal data class DiaryLoad(
    val entries: List<DiaryEntry> = emptyList(),
    val loading: Boolean = true,
    val error: DomainError? = null,
)

internal data class DiarySnapshot(
    val owner: DiaryOwner,
    val load: DiaryLoad,
    val drafts: DomainResult<List<DiaryDraft>>,
    val operations: List<SyncOperation>,
    val offline: Boolean,
)

@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
internal class DiaryViewModel @Inject constructor(
    private val session: ProfileSession,
    private val diary: MusicDiary,
    drafts: DiaryDraftRepository,
    outbox: SyncOutbox,
    profile: ProfileRepository,
    private val photos: PhotoGalleryReader,
    private val trackReader: TrackMetadataReader,
    private val draftPhotos: DiaryDraftPhotoStore,
) : ViewModel() {
    val account = session.accountId
    val identity = session.signInIdentity
    private val refresh = MutableStateFlow(0)
    private val owner = combine(account, identity, ::diaryOwner).distinctUntilChanged()
    val state = owner.flatMapLatest { active ->
        if (active == null) return@flatMapLatest flowOf(null)
        val operations = outbox.observe(active.account)
        val offline = profile.offline.distinctUntilChanged()
        var previous = DiaryLoad()
        val loads = combine(refresh, offline, operations) { retry, disconnected, pending ->
            Triple(retry, disconnected, pending.filter { it.isDiaryChange() }
                .map { it.identity.idempotencyKey })
        }.distinctUntilChanged().transformLatest {
            emit(previous.copy(loading = true))
            previous = load(active, previous)
            emit(previous)
        }
        combine(loads, drafts.observe(DiaryDraftScope.Account(active.account)), operations, offline) {
                load, local, pending, disconnected ->
            DiarySnapshot(active, load, local, pending, disconnected)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    fun refresh() { refresh.update { it + 1 } }

    fun owns(owner: DiaryOwner) = diaryOwner(account.value, identity.value) == owner

    suspend fun cover(owner: DiaryOwner, entry: UUID) =
        if (owns(owner)) (photos.read(PhotoGalleryType.EVENT, entry) as? DomainResult.Success)?.value
            ?.firstOrNull()?.takeIf { owns(owner) }
        else null

    suspend fun track(owner: DiaryOwner, id: UUID) =
        if (owns(owner)) (trackReader.read(listOf(id)) as? DomainResult.Success)?.value
            ?.firstOrNull { it.id == id }?.takeIf { owns(owner) }
        else null

    suspend fun draftCover(owner: DiaryOwner, draft: DiaryDraft) =
        if (owns(owner) && draft.scope == DiaryDraftScope.Account(owner.account)) {
            draft.input.photos.firstOrNull()?.let { draftPhotos.thumbnail(it.id) }?.takeIf { owns(owner) }
        } else null

    private suspend fun load(owner: DiaryOwner, previous: DiaryLoad): DiaryLoad =
        readDiaryPages(owner.account, previous, { owns(owner) }, diary::list)
}

internal suspend fun readDiaryPages(
    account: UUID,
    previous: DiaryLoad,
    owns: () -> Boolean,
    list: suspend (DiaryQuery) -> DomainResult<Page<DiaryEntry>>,
): DiaryLoad {
    val records = linkedMapOf<UUID, DiaryEntry>()
    var offset = 0
    var error: DomainError? = null
    var hasMore = true
    while (hasMore && owns()) {
        val result = list(DiaryQuery(page = PageRequest(offset = offset)))
        currentCoroutineContext().ensureActive()
        if (!owns()) return DiaryLoad()
        when (result) {
            is DomainResult.Success -> {
                val page = result.value
                page.items.filter { it.ownerId == account }.forEach { records.putIfAbsent(it.id, it) }
                hasMore = page.hasMore && page.items.isNotEmpty()
                offset += page.items.size
            }
            is DomainResult.Failure -> {
                error = result.error
                hasMore = false
            }
        }
    }
    val entries = when {
        !owns() || error?.blocksDiary() == true -> emptyList()
        error != null -> (records.values + previous.entries.filter { it.ownerId == account }).distinctBy(DiaryEntry::id)
        else -> records.values.toList()
    }
    return DiaryLoad(entries, loading = false, error = error)
}
internal fun SyncOperation.isDiaryChange() = edit is OfflineEdit.Diary ||
    edit == OfflineEdit.Delete(com.soundscape.app.core.domain.model.ShareKind.TRAVEL_EVENT)

internal fun diaryOwner(account: UUID?, identity: UUID?) =
    if (account == null || identity == null) null else DiaryOwner(account, identity)

internal fun DomainError.blocksDiary() = this == DomainError.Unauthenticated ||
    this == DomainError.Forbidden || this is DomainError.SessionUnavailable
