package com.soundscape.app.presentation.search

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.repository.SearchCategory
import com.soundscape.app.core.domain.repository.SearchHit
import com.soundscape.app.presentation.R

enum class SearchPlayback { Loading, Playing, Ready, Failed, External }

internal data class SearchTrackActions(
    val play: (SearchHit) -> Unit,
    val enqueue: ((SearchHit, Boolean) -> Unit)?,
)

@Composable
internal fun SearchPlaybackAction(hit: SearchHit, playback: SearchPlayback?, actions: SearchTrackActions) {
    if (hit.category != SearchCategory.TRACK || hit.availability == null) return
    val label = when (playback) {
        SearchPlayback.Playing -> R.string.search_pause_track
        SearchPlayback.Loading -> R.string.search_loading_track
        SearchPlayback.Ready -> R.string.search_resume_track
        SearchPlayback.Failed -> R.string.search_retry_track
        SearchPlayback.External -> R.string.search_open_track
        null -> if (hit.availability == TrackAvailability.EXTERNAL_ONLY) R.string.search_open_track
        else R.string.search_play_track
    }
    IconButton({ actions.play(hit) }, enabled = playback != SearchPlayback.Loading) {
        val icon = when {
            hit.availability == TrackAvailability.EXTERNAL_ONLY -> R.drawable.ic_external_link
            playback == SearchPlayback.Playing -> R.drawable.ic_pause
            else -> R.drawable.ic_play
        }
        Icon(painterResource(icon), stringResource(label),
            tint = com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme.colors.primary)
    }
    if (actions.enqueue != null) SearchQueueMenu { actions.enqueue.invoke(hit, it) }
}

@Composable
private fun SearchQueueMenu(enqueue: (Boolean) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }) {
            Icon(painterResource(R.drawable.ic_plus), stringResource(R.string.search_queue_add))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.search_queue_next)) }, onClick = {
                open = false
                enqueue(true)
            })
            DropdownMenuItem(text = { Text(stringResource(R.string.search_queue_last)) }, onClick = {
                open = false
                enqueue(false)
            })
        }
    }
}
