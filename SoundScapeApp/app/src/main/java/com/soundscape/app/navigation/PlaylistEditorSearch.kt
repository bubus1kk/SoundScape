package com.soundscape.app.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MusicSearch
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.repository.TrackSearcher
import com.soundscape.app.presentation.editor.EditorTrack
import com.soundscape.app.presentation.editor.EditorTrackSearch
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val SEARCH_DELAY_MS = 300L
private const val SEARCH_PAGE_SIZE = 20
private const val MAX_SEARCH_QUERY = 200
private const val MAX_SEARCH_OFFSET = 1000

@HiltViewModel
internal class PlaylistEditorSearch @Inject constructor(private val tracks: TrackSearcher) : ViewModel() {
    private val current = MutableStateFlow(EditorTrackSearch())
    val state = current.asStateFlow()
    private var request: Job? = null
    private var offset = 0

    fun query(value: String) = query(value, browse = false)

    fun query(value: String, browse: Boolean) {
        request?.cancel()
        offset = 0
        val query = value.take(MAX_SEARCH_QUERY)
        current.value = EditorTrackSearch(query)
        if (query.isNotBlank() || browse) load(delayed = query.isNotBlank())
    }

    fun more() {
        if (current.value.more && request?.isActive != true) load(delayed = false)
    }

    private fun load(delayed: Boolean) {
        val before = current.value
        val start = offset
        current.value = before.copy(loading = true, failed = false, more = false)
        request = viewModelScope.launch {
            if (delayed) delay(SEARCH_DELAY_MS)
            val search = MusicSearch(before.query.trim(), page = PageRequest(SEARCH_PAGE_SIZE, start))
            val result = tracks.search(search)
            ensureActive()
            current.value = when (result) {
                is DomainResult.Success -> {
                    val records = result.value.items.map { EditorTrack(it.id, it.title, it.artist) }
                    offset += result.value.items.size
                    before.copy(results = (before.results + records).distinctBy(EditorTrack::id),
                        more = result.value.hasMore && records.isNotEmpty() && offset <= MAX_SEARCH_OFFSET)
                }
                is DomainResult.Failure -> before.copy(failed = true, more = false)
            }
        }
    }
}
