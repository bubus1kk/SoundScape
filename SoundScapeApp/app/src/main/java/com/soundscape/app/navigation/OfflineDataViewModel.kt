package com.soundscape.app.navigation

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.soundscape.app.core.data.offline.OfflineSyncEngine
import com.soundscape.app.core.data.offline.PinDraftAttachments
import com.soundscape.app.core.domain.model.ConflictChoice
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.JourneyInput
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.LocalContentDraft
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.SyncOperation
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.repository.LocalContentDrafts
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.SyncOutbox
import com.soundscape.app.offline.OfflineWork
import com.soundscape.app.presentation.haptics.HapticEffect
import com.soundscape.app.presentation.haptics.HapticFeedbackController
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal enum class DraftKind { PLAYLIST, PIN, JOURNEY }

internal data class OfflineDataState(
    val scope: LocalAccountScope,
    val drafts: List<LocalContentDraft>,
    val operations: List<SyncOperation>,
)

internal data class DisplayedConflict(val operation: SyncOperation, val remote: String)

/** Exposes device-local drafts and durable sync actions for the selected account. */
@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
internal class OfflineDataViewModel @Inject constructor(
    profile: ProfileSession,
    private val drafts: LocalContentDrafts,
    outbox: SyncOutbox,
    private val engine: OfflineSyncEngine,
    private val work: OfflineWork,
    private val attachments: PinDraftAttachments,
    private val haptics: HapticFeedbackController,
) : ViewModel() {
    val account = profile.accountId
    val error = MutableStateFlow<LocalAccountScope?>(null)
    val comparison = MutableStateFlow<DisplayedConflict?>(null)

    val state = account.flatMapLatest { id ->
        val scope = id.localScope()
        val operations = if (id == null) flowOf(emptyList()) else outbox.observe(id)
        combine(drafts.observe(scope), operations) { editing, queued -> OfflineDataState(scope, editing, queued) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    fun create(scope: LocalAccountScope, kind: DraftKind) =
        action(scope, confirmPlaylist = kind == DraftKind.PLAYLIST) {
            val input = when (kind) {
                DraftKind.PLAYLIST -> LocalContentInput.Playlist(PlaylistInput("", Visibility.PRIVATE, emptyList()))
                DraftKind.PIN -> LocalContentInput.Pin()
                DraftKind.JOURNEY -> LocalContentInput.Journey(JourneyInput("", Visibility.PRIVATE, emptyList()))
            }
            drafts.save(scope, UUID.randomUUID(), input, null, null)
        }

    fun save(draft: LocalContentDraft, input: LocalContentInput) =
        action(draft.scope, confirmPlaylist = input is LocalContentInput.Playlist) {
            drafts.save(draft.scope, draft.id, input, draft.revision, draft.basedOnServerRevision)
        }

    fun delete(draft: LocalContentDraft) = action(draft.scope) {
        drafts.delete(draft.scope, draft.id, draft.revision)
    }

    fun submit(draft: LocalContentDraft) = action(draft.scope) {
        engine.submit(draft).also { result ->
            if (result is DomainResult.Success) work.enqueue(result.value.accountId)
        }
    }

    fun sync(scope: LocalAccountScope) = action(scope) { work.requestSync() }
    fun cleanup(scope: LocalAccountScope.Account) = action(scope) { engine.cleanupAttachments(scope.userId) }
    fun attach(draft: LocalContentDraft, uri: Uri) = action(draft.scope) { attachments.add(draft, uri) }
    fun removePhoto(draft: LocalContentDraft, index: Int) = action(draft.scope) { attachments.remove(draft, index) }

    fun compare(operation: SyncOperation) = action(operation.accountId.localScope()) {
        engine.conflictVersion(operation).also { version ->
            if (version is DomainResult.Success) comparison.value = DisplayedConflict(operation, version.value)
        }
    }

    fun resolve(operation: SyncOperation, choice: ConflictChoice) = action(operation.accountId.localScope()) {
        engine.resolve(operation, choice).also { result ->
            if (result is DomainResult.Success) {
                comparison.value = null
                work.enqueue(operation.accountId)
            }
        }
    }

    private fun action(
        scope: LocalAccountScope, confirmPlaylist: Boolean = false, block: suspend () -> DomainResult<*>,
    ) {
        viewModelScope.launch {
            if (scope != account.value.localScope()) return@launch
            val failed = try {
                val result = block()
                if (confirmPlaylist && result is DomainResult.Success && scope == account.value.localScope()) {
                    haptics.play(HapticEffect.Success)
                }
                result is DomainResult.Failure
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                true
            }
            error.value = scope.takeIf { failed }
        }
    }
}

internal fun UUID?.localScope(): LocalAccountScope =
    this?.let { LocalAccountScope.Account(it) } ?: LocalAccountScope.Guest
