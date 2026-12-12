package com.soundscape.app.navigation

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MediaShareToken
import com.soundscape.app.core.domain.model.SocialKind
import com.soundscape.app.core.domain.model.SocialState
import com.soundscape.app.core.domain.model.SocialTarget
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.SocialRepository
import com.soundscape.app.core.domain.usecase.CopyPublicPlaylistUseCase
import com.soundscape.app.playback.confirmTrackFavorite
import com.soundscape.app.presentation.haptics.HapticFeedbackController
import com.soundscape.app.presentation.playlist.PlaylistViewerContent
import com.soundscape.app.presentation.playlist.PlaylistViewerState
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

internal data class PlaylistViewerAccount(val account: UUID?, val identity: UUID?) {
    val signedIn: Boolean get() = account != null && identity != null
    val settled: Boolean get() = signedIn || (account == null && identity == null)
}

internal data class PlaylistViewerSession(
    val account: PlaylistViewerAccount? = null,
    val viewer: PlaylistViewerState = PlaylistViewerState(),
    val social: Map<SocialTarget, Boolean> = emptyMap(),
)

internal enum class PlaylistViewerNotice { ActionFailed, Copied }

@HiltViewModel
internal class PlaylistViewerViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val session: ProfileSession,
    private val loader: PlaylistViewerLoader,
    private val social: SocialRepository,
    links: PlaylistLinkStore,
    private val haptics: HapticFeedbackController = HapticFeedbackController.None,
) : ViewModel() {
    private val id = UUID.fromString(checkNotNull(handle.get<String>("playlistId")))
    private val linkKey = handle.get<String>("shareRequestId")?.let(UUID::fromString)
    private var link = linkKey?.let(links::take)?.takeIf { it.id == id }
    val shareToken: MediaShareToken? get() = link?.proof
    val account = session.accountId
    val signIn = session.signInIdentity
    private val current = MutableStateFlow(PlaylistViewerSession())
    val state = current.asStateFlow()
    private val notices = MutableSharedFlow<PlaylistViewerNotice>(extraBufferCapacity = 1)
    val messages = notices.asSharedFlow()
    private val socialRequests = mutableMapOf<SocialTarget, Job>()
    private var request: Job? = null
    private var copying: Job? = null
    private var copyIdentity: Pair<UUID, UUID>? = null

    init {
        viewModelScope.launch {
            session.restore()
            combine(account, signIn, ::PlaylistViewerAccount).collect { owner ->
                if (!owner.settled) return@collect
                if (current.value.account != null && current.value.account != owner) link = null
                clearSocialRequests()
                current.value = PlaylistViewerSession(account = owner)
                refresh(owner)
            }
        }
    }

    fun owns(owner: PlaylistViewerAccount): Boolean =
        owner.settled && owner == PlaylistViewerAccount(account.value, signIn.value)

    fun refresh(owner: PlaylistViewerAccount) {
        if (!owns(owner) || current.value.account != owner) return
        request?.cancel()
        current.update {
            val retained = it.viewer.content.takeIf { linkKey == null }
            it.copy(viewer = PlaylistViewerState(content = retained))
        }
        request = viewModelScope.launch { load(owner) }
    }

    fun refreshOnResume(owner: PlaylistViewerAccount) {
        if (!current.value.viewer.loading) refresh(owner)
    }

    fun currentPlaylist(owner: PlaylistViewerAccount): PlaylistViewerContent? =
        current.value.takeIf { owns(owner) && it.account == owner }?.viewer?.content

    fun readSocial(owner: PlaylistViewerAccount, target: SocialTarget) {
        if (target in current.value.social) return
        socialRequest(owner, target) { social.read(target) }
    }

    fun toggleSocial(owner: PlaylistViewerAccount, target: SocialTarget) {
        val active = current.value.social[target] ?: return
        socialRequest(owner, target, previous = active) { social.set(target, !active) }
    }

    fun copy(owner: PlaylistViewerAccount) {
        val content = currentPlaylist(owner) ?: return
        if (!owner.signedIn || content.visibility != Visibility.PUBLIC || copying?.isActive == true) return
        val (copy, key) = copyIdentity ?: (UUID.randomUUID() to UUID.randomUUID()).also { copyIdentity = it }
        copying = viewModelScope.launch {
            val result = CopyPublicPlaylistUseCase(social)(id, copy, key)
            ensureActive()
            if (currentPlaylist(owner) == null) return@launch
            if (result is DomainResult.Success) {
                copyIdentity = null
                notices.tryEmit(PlaylistViewerNotice.Copied)
            } else {
                notices.tryEmit(PlaylistViewerNotice.ActionFailed)
            }
        }
    }

    private suspend fun load(owner: PlaylistViewerAccount) {
        val viewer = if (linkKey != null) loader.readShared(id, shareToken)
            else loader.read(id, owner.account, currentPlaylist(owner))
        kotlin.coroutines.coroutineContext.ensureActive()
        if (!owns(owner)) return
        val playlist = viewer.content
        if (playlist == null) clearSocialRequests()
        update(owner) { copy(viewer = viewer, social = social.takeIf { playlist != null }.orEmpty()) }
        val author = playlist?.let { loader.author(it, owner.account) }
        kotlin.coroutines.coroutineContext.ensureActive()
        if (author != null) update(owner) {
            val updated = viewer.content?.takeIf { it == playlist }?.copy(author = author)
            copy(viewer = viewer.copy(content = updated ?: viewer.content))
        }
    }

    private fun socialRequest(
        owner: PlaylistViewerAccount,
        target: SocialTarget,
        previous: Boolean? = null,
        action: suspend () -> DomainResult<SocialState>,
    ) {
        val playlist = currentPlaylist(owner) ?: return
        val allowed = owner.signedIn && playlist.allowsSocial(target, owner.account)
        if (!allowed || socialRequests[target]?.isActive == true) return
        socialRequests[target] = viewModelScope.launch {
            val result = action()
            ensureActive()
            if (currentPlaylist(owner) == null) return@launch
            when (result) {
                is DomainResult.Success -> {
                    update(owner) { copy(social = social + (target to result.value.active)) }
                    haptics.confirmTrackFavorite(target, previous, previous?.not(), result.value)
                }
                is DomainResult.Failure -> {
                    if (result.error == DomainError.Forbidden || result.error == DomainError.NotFound) refresh(owner)
                    notices.tryEmit(PlaylistViewerNotice.ActionFailed)
                }
            }
        }
    }

    private fun update(owner: PlaylistViewerAccount, block: PlaylistViewerSession.() -> PlaylistViewerSession) {
        if (owns(owner)) current.update { if (it.account == owner) it.block() else it }
    }

    private fun clearSocialRequests() {
        socialRequests.values.forEach(Job::cancel)
        socialRequests.clear()
        copying?.cancel()
        copyIdentity = null
    }
}

private fun PlaylistViewerContent.allowsSocial(target: SocialTarget, account: UUID?): Boolean = when (target.kind) {
    SocialKind.FAVORITE -> occurrences.any { it.id == target.id }
    SocialKind.PLAYLIST_LIKE -> target.id == id && visibility == Visibility.PUBLIC
    SocialKind.SAVED_PLAYLIST -> target.id == id && visibility == Visibility.PUBLIC && ownerId != account
    SocialKind.PIN_LIKE -> false
}
