package com.soundscape.app.presentation.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import com.soundscape.app.presentation.media.artistLinks
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTypography
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.playlist.PlaylistIcon
import com.soundscape.app.presentation.playlist.PlaylistIconButton
import java.util.UUID

private const val PICKER_HEIGHT_FRACTION = 0.83f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorTrackPicker(
    state: EditorTrackSearch, selected: List<UUID>, offline: Boolean, change: (String) -> Unit,
    add: (EditorTrack) -> Unit, more: () -> Unit, retry: (() -> Unit)? = null, close: () -> Unit,
) {
    val colors = SoundScapeTheme.colors
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surface, scrimColor = colors.text.copy(alpha = 0.42f),
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp), dragHandle = { EditorPickerHandle() }) {
        Column(Modifier.fillMaxHeight(PICKER_HEIGHT_FRACTION).fillMaxWidth()
            .padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            EditorPanelHeader(R.string.playlist_editor_add_tracks, close)
            EditorPickerSearch(state.query, change)
            LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(top = 22.dp)) {
                items(state.results, key = EditorTrack::id) { track ->
                    EditorPickerRow(track, track.id in selected) { add(track) }
                }
                item("state") {
                    if (state.more) LaunchedEffect(state.results.size) { more() }
                    EditorPickerNotice(state, offline, browse = retry != null)
                    if (state.failed && retry != null) {
                        TextButton(retry) { Text(stringResource(R.string.pin_retry)) }
                    }
                }
            }
            EditorButton(R.string.playlist_editor_done, close, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun EditorPickerHandle() {
    Box(Modifier.fillMaxWidth().padding(top = 11.dp, bottom = 10.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(36.dp, 4.dp).background(SoundScapeTheme.colors.outline, CircleShape))
    }
}

@Composable
private fun EditorPickerNotice(state: EditorTrackSearch, offline: Boolean, browse: Boolean) {
    when {
        state.loading -> EditorNotice(R.drawable.ic_ss03_loader_circle, R.string.playlist_editor_loading)
        state.failed && offline -> EditorNotice(R.drawable.ic_offline, R.string.playlist_editor_offline)
        state.failed -> EditorNotice(R.drawable.ic_cloud_off, R.string.playlist_editor_load_error, error = true)
        (state.query.isNotBlank() || browse) && state.results.isEmpty() ->
            EditorNotice(R.drawable.ic_search, R.string.playlist_editor_no_results)
    }
}

@Composable
private fun EditorPickerSearch(query: String, change: (String) -> Unit) {
    val colors = SoundScapeTheme.colors
    BasicTextField(query, change, singleLine = true,
        textStyle = SoundScapeTypography.bodyMedium.copy(color = colors.text),
        decorationBox = { input ->
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).background(colors.surfaceAlt, RoundedCornerShape(22.dp))
                .padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PlaylistIcon(R.drawable.ic_search, null, colors.textMuted, size = 20.dp)
                Box(Modifier.weight(1f)) {
                    if (query.isBlank()) Text(stringResource(R.string.playlist_editor_track_search),
                        color = colors.textMuted, style = SoundScapeTypography.bodyMedium)
                    input()
                }
            }
        })
}

@Composable
private fun EditorPickerRow(track: EditorTrack, added: Boolean, add: () -> Unit) {
    val colors = SoundScapeTheme.colors
    Row(Modifier.fillMaxWidth().heightIn(min = 76.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        EditorTrackArtwork(track.id)
        Column(Modifier.weight(1f)) {
            Text(track.title, color = colors.text, style = SoundScapeTypography.labelLarge)
            val suffix = if (added) stringResource(R.string.playlist_editor_found_added) else null
            val subtitle = listOfNotNull(track.artist, suffix).joinToString(" · ")
            Text(artistLinks(track.id, subtitle, track.credits, track.artist),
                color = colors.textMuted, style = SoundScapeTypography.bodySmall)
        }
        if (added) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(24.dp).background(colors.success, CircleShape),
                    contentAlignment = Alignment.Center) {
                    PlaylistIcon(R.drawable.ic_ss04_check, stringResource(R.string.playlist_editor_found_added),
                        Color.White, size = 14.dp)
                }
            }
        } else {
            PlaylistIconButton(R.drawable.ic_ss04_circle_plus, stringResource(R.string.playlist_editor_add_track,
                track.title), add, tint = colors.primary)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorCoverMenu(close: () -> Unit, pick: () -> Unit, reset: () -> Unit, canReset: Boolean) {
    val colors = SoundScapeTheme.colors
    ModalBottomSheet(onDismissRequest = close, containerColor = colors.surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            EditorPanelHeader(R.string.playlist_editor_cover_title, close)
            EditorCoverOption(R.drawable.ic_image_plus, R.string.playlist_editor_cover_pick, true, pick)
            EditorCoverOption(R.drawable.ic_ss04_rotate_ccw, R.string.playlist_editor_cover_reset, canReset, reset)
        }
    }
}

@Composable
private fun EditorCoverOption(icon: Int, label: Int, enabled: Boolean, select: () -> Unit) {
    val colors = SoundScapeTheme.colors
    Surface(onClick = select, enabled = enabled, shape = RoundedCornerShape(12.dp), color = colors.surfaceAlt) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            PlaylistIcon(icon, null, if (enabled) colors.primary else colors.outline, size = 25.dp)
            Text(stringResource(label), style = SoundScapeTypography.labelLarge)
        }
    }
}

@Composable
fun EditorPanelHeader(label: Int, close: () -> Unit) {
    val colors = SoundScapeTheme.colors
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f), color = colors.text, style = SoundScapeTypography.titleMedium)
        PlaylistIconButton(R.drawable.ic_x, stringResource(R.string.playlist_editor_close), close, size = 18.dp)
    }
}

@Composable
fun EditorDecisionDialog(
    conflict: Boolean,
    currentTitle: String,
    currentCount: Int,
    remoteTitle: String? = null,
    remoteCount: Int = 0,
    first: () -> Unit,
    second: () -> Unit,
    third: () -> Unit,
) {
    val colors = SoundScapeTheme.colors
    Dialog(onDismissRequest = if (conflict) third else second) {
        Surface(shape = RoundedCornerShape(20.dp), color = colors.surface) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                val title = if (conflict) R.string.playlist_editor_conflict else R.string.playlist_editor_unsaved
                val hint = if (conflict) R.string.playlist_editor_conflict_hint
                    else R.string.playlist_editor_unsaved_hint
                PlaylistIcon(if (conflict) R.drawable.ic_ss04_git_compare else R.drawable.ic_ss04_file_warning,
                    null, colors.primary, size = 26.dp)
                Text(stringResource(title), style = SoundScapeTypography.titleMedium, textAlign = TextAlign.Center)
                Text(stringResource(hint), color = colors.textMuted, style = SoundScapeTypography.bodyMedium,
                    textAlign = TextAlign.Center)
                if (conflict && remoteTitle != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EditorVersion(R.string.playlist_editor_local, currentTitle, currentCount, Modifier.weight(1f))
                        EditorVersion(R.string.playlist_editor_remote, remoteTitle, remoteCount, Modifier.weight(1f))
                    }
                }
                EditorButton(if (conflict) R.string.playlist_editor_keep_local else R.string.playlist_editor_draft,
                    first, Modifier.fillMaxWidth(), enabled = !conflict || remoteTitle != null)
                val secondary = if (conflict) R.string.playlist_editor_keep_remote
                    else R.string.playlist_editor_continue
                EditorOutlineButton(secondary, second, enabled = !conflict || remoteTitle != null)
                Surface(onClick = third, shape = RoundedCornerShape(10.dp)) {
                    val dismiss = if (conflict) R.string.playlist_editor_later else R.string.playlist_editor_discard
                    Text(stringResource(dismiss),
                        Modifier.padding(16.dp), color = if (conflict) colors.textMuted else colors.danger,
                        style = SoundScapeTypography.labelLarge)
                }
            }
        }
    }
}

@Composable
fun EditorOutlineButton(label: Int, click: () -> Unit, enabled: Boolean = true) {
    val colors = SoundScapeTheme.colors
    Surface(onClick = click, enabled = enabled, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, colors.outline), color = colors.surface) {
        Text(stringResource(label), Modifier.padding(12.dp), color = colors.text,
            style = SoundScapeTypography.labelLarge, textAlign = TextAlign.Center)
    }
}

@Composable
private fun EditorVersion(label: Int, title: String, count: Int, modifier: Modifier) {
    val colors = SoundScapeTheme.colors
    Column(modifier.background(colors.surfaceAlt, RoundedCornerShape(12.dp)).padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val icon = if (label == R.string.playlist_editor_local) R.drawable.ic_smartphone else R.drawable.ic_ss04_cloud
        PlaylistIcon(icon, null, colors.primary)
        Text(stringResource(label), style = SoundScapeTypography.labelLarge)
        Text(title, style = SoundScapeTypography.bodySmall, textAlign = TextAlign.Center)
        Text(editorTrackCount(count), style = SoundScapeTypography.bodySmall)
    }
}
