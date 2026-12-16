package com.soundscape.app.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.repository.SearchHit
import com.soundscape.app.presentation.editor.EditorTrack
import com.soundscape.app.presentation.editor.EditorTrackPicker
import com.soundscape.app.presentation.editor.EditorTrackSearch
import com.soundscape.app.presentation.journey.JourneyEditor
import com.soundscape.app.presentation.journey.JourneyForm
import com.soundscape.app.presentation.journey.find
import kotlinx.coroutines.delay

@Composable
internal fun JourneyMusicPicker(
    editor: JourneyEditor, form: JourneyForm, busy: Boolean, notice: String?,
    dismiss: () -> Unit, choose: (SearchHit) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var result by remember(query) { mutableStateOf<DomainResult<List<SearchHit>>?>(null) }
    LaunchedEffect(editor, query) {
        if (query.isNotBlank()) {
            delay(JOURNEY_SEARCH_DEBOUNCE_MS)
            result = editor.find(query, true)
        }
    }
    val search = result
    val hits = (search as? DomainResult.Success)?.value.orEmpty().distinctBy { it.id }
    EditorTrackPicker(
        state = EditorTrackSearch(
            query = query,
            results = hits.map { EditorTrack(it.id, it.title, it.subtitle) },
            loading = busy || (query.isNotBlank() && search == null),
            failed = search is DomainResult.Failure || notice != null,
        ),
        selected = form.tracks.map { it.id },
        offline = (search as? DomainResult.Failure)?.error == DomainError.Network,
        change = { query = it },
        add = { track ->
            if (!busy && !form.playlistUnavailable && form.tracks.size < 100) {
                hits.firstOrNull { it.id == track.id }?.let(choose)
            }
        },
        more = {},
        close = dismiss,
    )
}
