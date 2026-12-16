package com.soundscape.app.navigation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import com.soundscape.app.presentation.editor.EditorPanelHeader
import com.soundscape.app.presentation.editor.EditorTrack
import com.soundscape.app.presentation.editor.OrderedTracks
import com.soundscape.app.presentation.editor.TrackOrderState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.soundscape.app.R
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MusicPin
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.repository.MusicPins
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.TrackMetadataReader
import com.soundscape.app.presentation.R as Ui
import com.soundscape.app.presentation.editor.EditorTrackPicker
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
internal class DiaryOptionsModel @Inject constructor(
    val tracks: TrackMetadataReader, val pins: MusicPins, val session: ProfileSession,
) : ViewModel()

private const val TRACK_LIMIT = 100

@Composable
internal fun DiaryMusic(form: DiaryFormState, status: DiaryFormStatus, order: TrackOrderState) {
    val offline = status.offline
    val model: DiaryOptionsModel = hiltViewModel()
    val search: PlaylistEditorSearch = hiltViewModel()
    var picking by remember { mutableStateOf(false) }
    var labels by remember { mutableStateOf(emptyMap<UUID, EditorTrack>()) }
    LaunchedEffect(form.tracks, offline) {
        val missing = form.tracks.filterNot(labels::containsKey)
        if (!offline && missing.isNotEmpty()) {
            val result = model.tracks.read(missing)
            if (result is DomainResult.Success) labels += result.value.associate {
                it.id to EditorTrack(it.id, it.title, it.artists, it.credits)
            }
        }
    }
    DiaryGroup(R.string.d18_music, stringResource(R.string.d18_count, form.tracks.size)) {
        Text(stringResource(R.string.d18_tracks), style = MaterialTheme.typography.bodySmall,
            color = SoundScapeTheme.colors.textMuted)
        if (form.tracks.isNotEmpty()) {
            OrderedTracks(order, form.tracks, labels, !status.busy, form::moveTrack) { index ->
                form.tracks = form.tracks.filterIndexed { position, _ -> position != index }
            }
        }
        if (form.tracks.size < TRACK_LIMIT) {
            TextButton({
                search.query("")
                picking = true
            }, Modifier.fillMaxWidth().diaryCard(), enabled = !order.active && !status.busy) {
                Text(stringResource(R.string.d18_catalog))
            }
        }
    }
    if (picking) {
        val result by search.state.collectAsStateWithLifecycle()
        EditorTrackPicker(result, form.tracks, offline, { search.query(it) }, { track ->
            if (track.id !in form.tracks && form.tracks.size < TRACK_LIMIT) {
                labels += track.id to track
                form.tracks += track.id
            }
        }, search::more, retry = if (result.query.isBlank()) null else ({ search.query(result.query) })) {
            picking = false
        }
    }
}

@Composable
internal fun DiaryOptions(form: DiaryFormState, offline: Boolean) {
    var visibility by remember { mutableStateOf(false) }
    var pins by remember { mutableStateOf(false) }
    DiaryGroup(R.string.d18_pin) {
        val label = if (form.pin == null) stringResource(R.string.d18_choose_pin)
            else form.pinTitle.ifBlank { form.place.ifBlank { stringResource(R.string.d18_pin) } }
        DiaryChoice(Ui.drawable.ic_map_pinned, label, stringResource(R.string.d18_link)) { pins = true }
    }
    DiaryGroup(R.string.d18_visibility) {
        DiaryChoice(if (form.visibility == Visibility.PRIVATE) Ui.drawable.ic_lock else Ui.drawable.ic_globe,
            stringResource(form.visibility.label()),
            if (form.visibility == Visibility.PRIVATE) stringResource(R.string.d18_only) else "") { visibility = true }
    }
    if (visibility) DiarySheet(R.string.d18_visibility, { visibility = false }) {
        listOf(Visibility.PRIVATE, Visibility.UNLISTED, Visibility.PUBLIC).forEach { option ->
            val icon = when (option) {
                Visibility.PRIVATE -> Ui.drawable.ic_lock
                Visibility.PUBLIC -> Ui.drawable.ic_globe
                Visibility.UNLISTED -> Ui.drawable.ic_external_link
            }
            DiaryOption(icon, stringResource(option.label()), option == form.visibility) {
                form.visibility = option
                visibility = false
            }
        }
    }
    if (pins) DiaryPins(form, offline) { pins = false }
}

private fun Visibility.label() = when (this) {
    Visibility.PRIVATE -> R.string.d18_private
    Visibility.PUBLIC -> R.string.d18_public
    Visibility.UNLISTED -> R.string.d18_unlisted
}

@Composable
private fun DiaryPins(form: DiaryFormState, offline: Boolean, close: () -> Unit) {
    val model: DiaryOptionsModel = hiltViewModel()
    var items by remember { mutableStateOf(emptyList<MusicPin>()) }
    var offset by remember { mutableIntStateOf(0) }
    var more by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(offline, offset, loading) {
        val owner = model.session.accountId.value
        if (!offline && loading && owner != null) {
            val result = model.pins.listMine(PageRequest(offset = offset))
            if (result is DomainResult.Success && owner == model.session.accountId.value) {
                val page = result.value.items
                items = (items + page.filter { it.ownerId == owner }).distinctBy { it.id }
                more = result.value.hasMore && page.isNotEmpty()
                offset += page.size
            } else failed = true
            loading = false
        }
    }
    DiarySheet(R.string.d18_pin, close) {
        DiaryOption(Ui.drawable.ic_map_pinned, stringResource(R.string.d18_choose_pin), form.pin == null) {
            form.pin = null
            form.pinVisibility = null
            form.pinTitle = ""
            close()
        }
        items.forEach { pin ->
            DiaryOption(Ui.drawable.ic_map_pin, pin.title, form.pin == pin.id) {
                form.pin = pin.id
                form.pinVisibility = pin.visibility
                form.pinTitle = pin.title
                form.point = pin.coordinates
                form.place = pin.title
                close()
            }
        }
        when {
            offline -> Text(stringResource(R.string.album_offline))
            loading -> CircularProgressIndicator()
            failed || more -> TextButton({ failed = false; loading = true }) {
                Text(stringResource(if (failed) R.string.d18_retry else R.string.d18_more))
            }
            items.isEmpty() -> Text(stringResource(R.string.d18_no_pins))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DiarySheet(title: Int, close: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(onDismissRequest = close, sheetMaxWidth = 560.dp,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SoundScapeTheme.colors.surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
            EditorPanelHeader(title, close)
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
        }
    }
}

@Composable
private fun DiaryOption(icon: Int, title: String, checked: Boolean, choose: () -> Unit) {
    val colors = SoundScapeTheme.colors
    val fill = if (checked) colors.primarySoft else colors.surface
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(fill)
        .selectable(checked, role = Role.RadioButton, onClick = choose).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), null, Modifier.size(22.dp), colors.primary)
        Text(title, Modifier.weight(1f), color = colors.text, style = MaterialTheme.typography.labelLarge)
        RadioButton(checked, onClick = null)
    }
}
