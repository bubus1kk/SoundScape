package com.soundscape.app.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.soundscape.app.R
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.ListeningEvent
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.repository.ListeningHistory
import com.soundscape.app.core.domain.repository.PlaybackController
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.TrackMetadataCache
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class HistoryRow(val event: ListeningEvent, val track: PlaybackTrack)
internal data class HistoryState(
    val scope: LocalAccountScope,
    val enabled: Boolean,
    val page: DomainResult<Page<HistoryRow>>,
)

/** Displays and edits only the history partition of the active account. */
@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
internal class ListeningHistoryViewModel @Inject constructor(
    private val profile: ProfileSession,
    private val history: ListeningHistory,
    private val metadata: TrackMetadataCache,
    private val playback: PlaybackController,
) : ViewModel() {
    private val refresh = MutableStateFlow(0)
    private val offset = MutableStateFlow(0)
    private val errorScope = MutableStateFlow<LocalAccountScope?>(null)
    val account = profile.accountId
    private val signIn = profile.signInIdentity
    private var pageOwner = account.value to signIn.value
    val actionError = errorScope
    val state = combine(account, signIn, ::Pair).flatMapLatest { owner ->
        if (pageOwner != owner) {
            pageOwner = owner
            offset.value = 0
            errorScope.value = null
        }
        val scope = owner.first.localScope()
        combine(history.enabled(scope), refresh, offset) { enabled, _, start ->
            val page = when (val stored = history.list(scope, PageRequest(offset = start))) {
                is DomainResult.Failure -> stored
                is DomainResult.Success -> DomainResult.Success(Page(stored.value.items.map { historyRow(it) },
                    stored.value.hasMore))
            }
            HistoryState(scope, enabled, page)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    private suspend fun historyRow(event: ListeningEvent): HistoryRow {
        val track = metadata.read(event.trackId)?.track
        return HistoryRow(event, PlaybackTrack(event.trackId, track?.title ?: event.trackId.toString(), track?.artist))
    }

    fun next() { offset.update { it + PageRequest().limit } }
    fun previous() { offset.update { (it - PageRequest().limit).coerceAtLeast(0) } }
    val position = offset

    fun play(scope: LocalAccountScope, row: HistoryRow) = change(scope) { playback.play(listOf(row.track)) }
    fun delete(scope: LocalAccountScope, row: HistoryRow) = change(scope) { history.delete(scope, row.event.id) }
    fun clear(scope: LocalAccountScope) = change(scope, resetPage = true) { history.clear(scope) }
    fun setEnabled(scope: LocalAccountScope, enabled: Boolean) = change(scope) { history.setEnabled(scope, enabled) }

    private fun change(scope: LocalAccountScope, resetPage: Boolean = false, action: suspend () -> DomainResult<Unit>) {
        val origin = signIn.value
        viewModelScope.launch {
            if (scope != account.value.localScope() || origin != signIn.value) return@launch
            val result = action()
            if (scope != account.value.localScope() || origin != signIn.value) return@launch
            if (resetPage) offset.value = 0
            errorScope.value = if (result is DomainResult.Failure) scope else null
            refresh.update { it + 1 }
        }
    }
}

/** The existing profile history destination backed by Room. */
@Composable
internal fun ListeningHistoryRoute(back: () -> Unit) {
    val model: ListeningHistoryViewModel = hiltViewModel()
    val account by model.account.collectAsStateWithLifecycle()
    val position by model.position.collectAsStateWithLifecycle()
    val actionError by model.actionError.collectAsStateWithLifecycle()
    val loaded by model.state.collectAsStateWithLifecycle()
    val scope = account?.let { LocalAccountScope.Account(it) } ?: LocalAccountScope.Guest
    val state = loaded?.takeIf { it.scope == scope }

    LazyColumn(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            TextButton(onClick = back) { Text(stringResource(R.string.offline_back)) }
            Text(stringResource(com.soundscape.app.presentation.R.string.profile_history))
        }
        if (state != null) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Switch(checked = state.enabled, onCheckedChange = { model.setEnabled(scope, it) })
                    Text(stringResource(R.string.offline_history_record))
                }
                TextButton(onClick = { model.clear(scope) }) { Text(stringResource(R.string.offline_history_clear)) }
            }
            val page = (state.page as? DomainResult.Success)?.value
            if (page == null || actionError == scope) {
                item { Text(stringResource(R.string.offline_history_error)) }
            }
            if (page != null) {
                if (page.items.isEmpty()) item { Text(stringResource(R.string.offline_history_empty)) }
                items(page.items, key = { it.event.id }) { row ->
                    Text(row.track.title ?: row.event.trackId.toString())
                    Text(row.event.playedAt.toString())
                    Row {
                        TextButton(onClick = { model.play(scope, row) }) { Text(stringResource(R.string.offline_play)) }
                        TextButton(onClick = { model.delete(scope, row) }) {
                            Text(stringResource(R.string.offline_delete))
                        }
                    }
                }
                item {
                    Row {
                        if (position > 0) TextButton(onClick = model::previous) {
                            Text(stringResource(R.string.offline_previous))
                        }
                        if (page.hasMore) TextButton(onClick = model::next) {
                            Text(stringResource(R.string.offline_next))
                        }
                    }
                }
            }
        }
    }
}
