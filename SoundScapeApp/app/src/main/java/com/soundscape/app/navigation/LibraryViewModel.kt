package com.soundscape.app.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.LocalContentDraft
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.SocialKind
import com.soundscape.app.core.domain.model.SocialTarget
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.repository.ContentScope
import com.soundscape.app.core.domain.repository.LocalContentDrafts
import com.soundscape.app.core.domain.repository.MusicJourneys
import com.soundscape.app.core.domain.repository.PlaylistLibrary
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.SocialRepository
import com.soundscape.app.core.domain.usecase.CopyPublicPlaylistUseCase
import com.soundscape.app.presentation.library.LibraryItem
import com.soundscape.app.presentation.library.LibraryMutation
import com.soundscape.app.presentation.library.LibraryOwner
import com.soundscape.app.presentation.library.LibrarySource
import com.soundscape.app.presentation.library.LibraryState
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
internal class LibraryViewModel @Inject constructor(
    private val session: ProfileSession,
    private val playlists: PlaylistLibrary,
    private val social: SocialRepository,
    private val journeys: MusicJourneys,
    private val drafts: LocalContentDrafts,
) : ViewModel() {
    val account = session.accountId
    val signIn = session.signInIdentity
    private val current = MutableStateFlow(LibraryState())
    val state = current.asStateFlow()
    private val requests = mutableMapOf<LibrarySource, Job>()
    private var draftRequest: Job? = null
    private val mutations = mutableMapOf<UUID, Job>()
    private val copyIds = mutableMapOf<UUID, Pair<UUID, UUID>>()
    private val failed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val failures = failed.asSharedFlow()

    init {
        viewModelScope.launch {
            combine(account, signIn, ::libraryOwner).collect(::reset)
        }
    }

    private fun reset(owner: LibraryOwner?) {
        requests.values.forEach(Job::cancel)
        requests.clear()
        draftRequest?.cancel()
        mutations.values.forEach(Job::cancel)
        mutations.clear()
        copyIds.clear()
        current.value = LibraryState(owner = owner)
        if (owner == null || !owns(owner)) return
        refresh(owner)
        draftRequest = viewModelScope.launch {
            drafts.observe(LocalAccountScope.Account(owner.account)).collect { result ->
                if (owns(owner)) update(owner) { copy(drafts = result.mapNotNull(::visibleDraft)) }
            }
        }
    }

    fun owns(owner: LibraryOwner): Boolean = owner == libraryOwner(account.value, signIn.value)

    fun refresh(owner: LibraryOwner) {
        LibrarySource.entries.forEach { refresh(owner, it) }
    }

    fun refresh(owner: LibraryOwner, source: LibrarySource) {
        if (current.value.owner != owner || !owns(owner)) return
        requests[source]?.cancel()
        request(owner, source, offset = 0)
    }

    fun loadMore(owner: LibraryOwner, source: LibrarySource) {
        val unavailable = current.value.owner != owner || !owns(owner) || requests[source]?.isActive == true
        if (unavailable) return
        val page = current.value.page(source)
        val offset = page.nextOffset ?: return
        request(owner, source, offset)
    }

    fun mutate(owner: LibraryOwner, item: LibraryItem.Playlist, mutation: LibraryMutation) {
        if (!owns(owner) || !item.saved || mutations[item.id]?.isActive == true) return
        mutations[item.id] = viewModelScope.launch {
            if (!owns(owner)) return@launch
            val result = mutateSaved(item.id, mutation)
            ensureActive()
            if (!owns(owner)) return@launch
            when (result) {
                is DomainResult.Success -> {
                    if (mutation == LibraryMutation.Copy) copyIds.remove(item.id)
                    if (mutation == LibraryMutation.Unsave) removeSaved(owner, item.id)
                    val source = if (mutation == LibraryMutation.Copy) LibrarySource.Own else LibrarySource.Saved
                    refresh(owner, source)
                }
                is DomainResult.Failure -> failed.tryEmit(Unit)
            }
        }
    }

    private fun removeSaved(owner: LibraryOwner, id: UUID) {
        update(owner) {
            val previous = page(LibrarySource.Saved)
            val updated = previous.copy(items = previous.items.filterNot { it.id == id })
            copy(collections = collections + (LibrarySource.Saved to updated))
        }
    }

    private suspend fun mutateSaved(id: UUID, mutation: LibraryMutation): DomainResult<*> {
        if (mutation == LibraryMutation.Unsave) return social.set(SocialTarget(SocialKind.SAVED_PLAYLIST, id), false)
        val (copy, key) = copyIds.getOrPut(id) { UUID.randomUUID() to UUID.randomUUID() }
        return CopyPublicPlaylistUseCase(social)(id, copy, key)
    }

    private fun request(owner: LibraryOwner, source: LibrarySource, offset: Int) {
        update(owner) { copy(collections = collections + (source to page(source).copy(loading = true, error = null))) }
        requests[source] = viewModelScope.launch {
            if (!owns(owner)) return@launch
            val (result, count) = read(owner, source, PageRequest(offset = offset))
            ensureActive()
            if (!owns(owner)) return@launch
            update(owner) { copy(collections = collections + (source to page(source).apply(offset, result, count))) }
        }
    }

    private fun update(owner: LibraryOwner, block: LibraryState.() -> LibraryState) {
        current.update { if (it.owner == owner) it.block() else it }
    }

    private suspend fun read(owner: LibraryOwner, source: LibrarySource, page: PageRequest) = when (source) {
        LibrarySource.Own -> playlists.list(ContentScope.MINE, page).asLibraryPage {
            it.takeIf { item -> item.ownerId == owner.account }?.let { item -> LibraryItem.Playlist(item, false) }
        }
        LibrarySource.Saved -> social.savedPlaylists(page).asLibraryPage {
            it.source.takeIf { item -> item.ownerId != owner.account && item.visibility == Visibility.PUBLIC }
                ?.let { item -> LibraryItem.Playlist(item, true) }
        }
        LibrarySource.Favorites -> social.favorites(page).asLibraryPage { LibraryItem.Favorite(it) }
        LibrarySource.Journeys -> journeys.list(ContentScope.MINE, page).asLibraryPage {
            it.takeIf { item -> item.ownerId == owner.account }?.let { journey -> LibraryItem.Journey(journey) }
        }
    }
}

internal fun libraryOwner(account: UUID?, signIn: UUID?): LibraryOwner? =
    if (account == null || signIn == null) null else LibraryOwner(account, signIn)

private fun <T> DomainResult<Page<T>>.asLibraryPage(mapper: (T) -> LibraryItem?):
    Pair<DomainResult<Page<LibraryItem>>, Int> = when (this) {
    is DomainResult.Success -> {
        DomainResult.Success(Page(value.items.mapNotNull(mapper), value.hasMore)) to value.items.size
    }
    is DomainResult.Failure -> this to 0
}

private fun visibleDraft(draft: LocalContentDraft): LibraryItem.Draft? {
    if (draft.syncedLocalRevision == draft.revision && draft.queuedOperation == null) return null
    val title = when (val input = draft.input) {
        is LocalContentInput.Playlist -> input.input.title
        is LocalContentInput.Journey -> input.input.title
        is LocalContentInput.Pin -> null
    }
    return title?.let { LibraryItem.Draft(draft, it) }
}
