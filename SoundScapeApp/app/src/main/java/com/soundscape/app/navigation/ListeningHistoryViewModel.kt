package com.soundscape.app.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.ListeningEvent
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.repository.ListeningHistory
import com.soundscape.app.core.domain.repository.PlaybackController
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.network.ConnectivityChecker
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class HistoryRow(
    val event: ListeningEvent,
    val track: PlaybackTrack,
    val availability: TrackAvailability? = null,
)
internal data class HistoryState(
    val scope: LocalAccountScope,
    val enabled: Boolean,
    val page: DomainResult<Page<HistoryRow>>,
    val signIn: UUID?,
    val retained: Page<HistoryRow>? = null,
    val cleared: Boolean = false,
    val loading: Boolean = false,
)

/** Displays and edits only the history partition of the active account. */
@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
internal class ListeningHistoryViewModel @Inject constructor(
    profile: ProfileSession,
    private val history: ListeningHistory,
    private val metadata: HistoryTrackLookup,
    private val playback: PlaybackController,
    connectivity: ConnectivityChecker = ConnectivityChecker { false },
) : ViewModel() {
    private val refresh = MutableStateFlow(0)
    private val offset = MutableStateFlow(0)
    private val errorScope = MutableStateFlow<LocalAccountScope?>(null)
    val offline = connectivity.observeOffline()
    val account = profile.accountId
    val signIn = profile.signInIdentity
    private var pageOwner = account.value to signIn.value
    private var cleared = false
    private var retained: Page<HistoryRow>? = null
    val actionError = errorScope
    val state = combine(account, signIn, ::Pair).flatMapLatest { owner ->
        if (pageOwner != owner) {
            pageOwner = owner
            offset.value = 0
            errorScope.value = null
            cleared = false
            retained = null
        }
        val scope = owner.first.localScope()
        var tracking = true
        val preference = refresh.flatMapLatest {
            history.enabled(scope).map<Boolean, Boolean?> { it }.catch { emit(null) }
        }
        combine(preference, offset, offline, ::Triple)
            .transformLatest { (enabled, start, disconnected) ->
                if (enabled == null) {
                    emit(HistoryState(scope, tracking, DomainResult.Failure(DomainError.Unexpected),
                        owner.second, retained, cleared))
                    return@transformLatest
                }
                tracking = enabled
                retained?.let {
                    emit(HistoryState(scope, enabled, DomainResult.Success(it), owner.second, it, cleared,
                        loading = true))
                }
                val page = loadPage(scope, start, disconnected)
                if (page is DomainResult.Success) {
                    if (page.value.items.isEmpty() && start > 0) {
                        previous()
                        return@transformLatest
                    }
                    if (page.value.items.isNotEmpty()) cleared = false
                    retained = page.value
                }
                emit(HistoryState(scope, enabled, page, owner.second, retained, cleared))
            }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    private suspend fun loadPage(scope: LocalAccountScope, start: Int, disconnected: Boolean) =
        when (val stored = history.list(scope, PageRequest(offset = start))) {
            is DomainResult.Failure -> stored
            is DomainResult.Success -> {
                val tracks = metadata.read(stored.value.items.map(ListeningEvent::trackId), disconnected)
                val rows = stored.value.items.map { event ->
                    val details = tracks.getValue(event.trackId)
                    HistoryRow(event, details.playback, details.cached?.availability)
                }
                DomainResult.Success(Page(rows, stored.value.hasMore))
            }
        }

    fun next() { offset.update { it + PageRequest().limit } }
    fun previous() { offset.update { (it - PageRequest().limit).coerceAtLeast(0) } }
    fun retry() { refresh.update { it + 1 } }
    val position = offset

    fun play(scope: LocalAccountScope, row: HistoryRow, origin: UUID? = signIn.value) =
        change(scope, origin) { playback.play(listOf(row.track)) }

    fun delete(scope: LocalAccountScope, row: HistoryRow, origin: UUID? = signIn.value) =
        change(scope, origin, onSuccess = {
            retained = retained?.let { page -> page.copy(items = page.items.filterNot { it.event.id == row.event.id }) }
        }) { history.delete(scope, row.event.id) }

    fun clear(scope: LocalAccountScope, origin: UUID? = signIn.value) =
        change(scope, origin, onSuccess = {
            cleared = true
            retained = Page(emptyList(), false)
            offset.value = 0
        }) { history.clear(scope) }

    fun setEnabled(scope: LocalAccountScope, enabled: Boolean, origin: UUID? = signIn.value) =
        change(scope, origin) { history.setEnabled(scope, enabled) }

    private fun change(
        scope: LocalAccountScope, origin: UUID?, onSuccess: () -> Unit = {}, action: suspend () -> DomainResult<Unit>,
    ) {
        viewModelScope.launch {
            if (scope != account.value.localScope() || origin != signIn.value) return@launch
            val result = action()
            if (scope != account.value.localScope() || origin != signIn.value) return@launch
            if (result is DomainResult.Success && pageOwner == (account.value to origin)) onSuccess()
            errorScope.value = if (result is DomainResult.Failure) scope else null
            retry()
        }
    }
}

internal fun UUID?.localScope(): LocalAccountScope =
    this?.let { LocalAccountScope.Account(it) } ?: LocalAccountScope.Guest
