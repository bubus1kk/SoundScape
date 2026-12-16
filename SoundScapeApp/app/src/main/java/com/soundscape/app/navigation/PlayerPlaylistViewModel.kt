package com.soundscape.app.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.soundscape.app.R
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.model.Playlist
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.PlaylistSummary
import com.soundscape.app.core.domain.repository.ContentScope
import com.soundscape.app.core.domain.repository.PlaylistLibrary
import com.soundscape.app.core.domain.repository.PlaylistReader
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.presentation.editor.EditorTrack
import com.soundscape.app.presentation.editor.PlaylistEditorForm
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class PlayerPicker(
    val owner: EditorSession,
    val track: PlaybackTrack,
    val choices: List<PlaylistSummary> = emptyList(),
    val membership: Map<UUID, Boolean> = emptyMap(),
    val next: Int? = null,
    val busy: Boolean = false,
    val notice: Int? = null,
    val saved: Playlist? = null,
    val pending: PlayerWrite? = null,
    val draftTitle: String? = null,
)

internal data class PlayerWrite(val mutation: MutationIdentity, val input: PlaylistInput)

@HiltViewModel
internal class PlayerPlaylistViewModel @Inject constructor(
    private val session: ProfileSession,
    private val library: PlaylistLibrary,
    private val reader: PlaylistReader,
) : ViewModel() {
    private val current = MutableStateFlow<PlayerPicker?>(null)
    val state = current.asStateFlow()
    private var job: Job? = null

    init {
        viewModelScope.launch {
            session.signInIdentity.collect { if (current.value?.owner?.identity != it) close() }
        }
    }

    fun open(track: PlaybackTrack): Boolean {
        val account = session.accountId.value
        val identity = session.signInIdentity.value
        if (account == null || identity == null) return false
        val owner = EditorSession(account, identity)
        close()
        current.value = PlayerPicker(owner, track)
        load()
        return true
    }

    fun close() {
        job?.cancel()
        current.value = null
    }

    private fun runAction(block: suspend (PlayerPicker) -> PlayerPicker) {
        val picker = current.value ?: return
        if (picker.busy || !active(picker)) return
        val loading = picker.copy(busy = true, notice = null)
        current.value = loading
        job = viewModelScope.launch {
            val result = block(picker)
            if (current.value === loading && active(picker)) current.value = result.copy(busy = false)
        }
    }

    private fun active(picker: PlayerPicker) = session.accountId.value == picker.owner.account &&
        session.signInIdentity.value == picker.owner.identity

    fun load() = runAction { picker ->
        val offset = picker.next ?: 0
        when (val page = library.list(ContentScope.MINE, PageRequest(offset = offset))) {
            is DomainResult.Failure -> picker.failed(page.error)
            is DomainResult.Success -> {
                val rows = page.value.items
                val mine = rows.filter { it.ownerId == picker.owner.account && !it.isEditorial }
                val previous = if (offset == 0) emptyList() else picker.choices
                val membership = picker.membership.toMutableMap()
                for (list in mine) {
                    val read = reader.read(list.id)
                    when (val details = read.retainedAfter ?: read.result) {
                        is DomainResult.Success -> membership[list.id] = details.value.items.any {
                            it.track.id == picker.track.id
                        }
                        is DomainResult.Failure -> return@runAction picker.failed(details.error)
                    }
                }
                picker.copy(membership = membership, choices = (previous + mine).distinctBy { it.id }, notice = null,
                    next = (offset + rows.size).takeIf { page.value.hasMore && rows.isNotEmpty() })
            }
        }
    }

    fun select(id: UUID) = runAction { picker ->
        if (picker.choices.none { it.id == id }) return@runAction picker
        val read = reader.read(id)
        val result = read.retainedAfter ?: read.result
        when (result) {
            is DomainResult.Failure -> picker.failed(result.error)
            is DomainResult.Success -> {
                val list = result.value
                if (list.id == id && list.ownerId == picker.owner.account && !list.isEditorial) {
                    append(picker, list)
                } else picker.failed(DomainError.Forbidden)
            }
        }
    }

    fun editTitle(title: String?) {
        val picker = current.value ?: return
        if (!picker.busy && picker.pending == null) current.value = picker.copy(draftTitle = title, notice = null)
    }

    fun create() = runAction { append(it, null, it.draftTitle.orEmpty().trim()) }

    fun retry() = runAction { picker -> picker.pending?.let { save(picker, it) } ?: picker }

    private suspend fun append(picker: PlayerPicker, list: Playlist?, title: String = ""): PlayerPicker {
        val empty = PlaylistEditorForm().input
        val input = list?.editorInput() ?: empty.copy(title = title)
        val track = picker.track
        val selected = track.id in input.trackIds
        val form = if (selected) PlaylistEditorForm(input).remove(input.trackIds.indexOf(track.id))
            else PlaylistEditorForm(input).add(EditorTrack(track.id, track.title.orEmpty(), track.artist))
        return when {
            form.input == input -> picker.copy(notice = R.string.player_playlist_full)
            !form.valid -> picker.copy(notice = R.string.player_playlist_invalid)
            else -> {
                val mutation = MutationIdentity(picker.owner.account, list?.id ?: UUID.randomUUID(),
                    UUID.randomUUID(), list?.revision)
                save(picker, PlayerWrite(mutation, form.input))
            }
        }
    }

    private suspend fun save(picker: PlayerPicker, write: PlayerWrite): PlayerPicker {
        if (!active(picker)) return picker
        val key = write.mutation
        return when (val response = library.save(key, write.input)) {
            is DomainResult.Failure -> picker.copy(pending = write).failed(response.error)
            is DomainResult.Success -> {
                val saved = response.value
                val confirmed = saved.id == key.objectId && saved.ownerId == key.accountId && !saved.isEditorial &&
                    saved.revision > (key.expectedRevision ?: 0L) &&
                    saved.items.map { it.track.id } == write.input.trackIds
                if (confirmed) picker.copy(membership = picker.membership +
                    (saved.id to saved.items.any { it.track.id == picker.track.id }), notice = null, pending = null)
                else picker.copy(pending = write, notice = R.string.player_playlist_failed)
            }
        }
    }
}

private fun PlayerPicker.failed(error: DomainError) = when (error) {
    DomainError.VersionConflict, is DomainError.RevisionMismatch, DomainError.AlreadyExists ->
        copy(notice = R.string.player_playlist_conflict, pending = null)
    DomainError.Forbidden, DomainError.NotFound -> copy(notice = R.string.player_playlist_denied, pending = null)
    DomainError.Unauthenticated -> copy(notice = R.string.full_player_sign_in, pending = null)
    is DomainError.Validation -> copy(notice = R.string.player_playlist_invalid, pending = null)
    else -> copy(notice = R.string.player_playlist_failed)
}
