package com.soundscape.app.presentation.diary

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.window.Dialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButtonVariant
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.soundscape.app.presentation.media.artistLinks
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTopBarShape
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.DiaryEntry
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.presentation.R
import androidx.compose.ui.unit.sp
import java.util.UUID

enum class EntryDeletion { None, Busy, Failed, Done }

enum class EntryProblem { Guest, Missing, Offline, Failed }

data class EntryUi(
    val entry: DiaryEntry? = null,
    val problem: EntryProblem? = null,
    val notice: Int? = null,
    val deletion: EntryDeletion = EntryDeletion.None,
    val editable: Boolean = false,
    val playing: UUID? = null,
)

class EntryActions(
    val back: () -> Unit,
    val retry: () -> Unit,
    val signIn: () -> Unit,
    val edit: (DiaryDestination.Edit) -> Unit,
    val delete: () -> Unit,
    val cancel: () -> Unit,
    val play: (Track) -> Unit,
)

@Composable
fun DiaryEntryScreen(
    state: EntryUi, actions: EntryActions, mapKey: String, offline: Boolean,
    photo: @Composable (Int, Modifier, Boolean) -> Unit,
    track: @Composable (UUID) -> Track?,
) {
    val entry = state.entry
    val colors = SoundScapeTheme.colors
    var gallery by rememberSaveable { mutableStateOf(false) }
    var map by rememberSaveable { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize().background(colors.background)) {
        when {
            entry == null -> {
                EntryHeader(actions.back) { Spacer(Modifier.size(48.dp)) }
                EntryEmpty(state.problem, actions)
            }
            gallery && entry.photos.isNotEmpty() -> EntryGallery(entry.photos.size, { gallery = false }, photo)
            map && entry.coordinates != null -> {
                EntryHeader({ map = false }) { Spacer(Modifier.size(48.dp)) }
                EntryMap(entry, mapKey, offline) { map = false }
            }
            else -> {
                EntryHeader(actions.back) {
                    EntryMenu(state, offline, { actions.edit(DiaryDestination.Edit(entry.id)) },
                        { map = true }, { confirm = true })
                }
                EntryBody(state, actions, { gallery = true }, { map = true }, photo, track, scroll)
            }
        }
    }
    androidx.activity.compose.BackHandler(gallery || map || state.deletion == EntryDeletion.Busy) {
        gallery = false
        map = false
    }
    if (entry != null && (confirm || state.deletion in listOf(EntryDeletion.Busy, EntryDeletion.Failed))) {
        DeletePrompt(state.deletion, actions.delete) { confirm = false; actions.cancel() }
    }
}

@Composable
private fun EntryMap(entry: DiaryEntry, key: String, offline: Boolean, close: () -> Unit) {
    val record = DiaryRecord(entry.id, entry.title, entry.date, entry.locationName, entry.body,
        entry.coordinates, entry.trackIds, entry.photos.size, entry.visibility, DiaryRecordStatus.Saved)
    DiaryMap(listOf(record), key, offline, { close() }, Modifier.fillMaxSize(), close)
}

@Composable
private fun EntryHeader(back: () -> Unit, end: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().background(SoundScapeTheme.colors.surface, SoundScapeTopBarShape)
        .height(56.dp).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        DiaryIconButton(R.drawable.ic_ss03_chevron_left, R.string.diary_back, back)
        Text(stringResource(R.string.entry_title), Modifier.weight(1f), textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 16.sp), color = SoundScapeTheme.colors.text)
        end()
    }
}

@Composable
private fun EntryMenu(state: EntryUi, offline: Boolean, edit: () -> Unit, map: () -> Unit, delete: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        DiaryIconButton(R.drawable.ic_ellipsis, R.string.entry_actions) { open = true }
        DropdownMenu(open, { open = false }, containerColor = SoundScapeTheme.colors.surface) {
            DropdownMenuItem({ Text(stringResource(R.string.entry_edit)) }, { open = false; edit() },
                enabled = state.editable, leadingIcon = { DiaryIcon(R.drawable.ic_ss02_pencil) })
            if (state.entry?.coordinates != null) {
                DropdownMenuItem({ Text(stringResource(R.string.entry_map)) }, { open = false; map() },
                    leadingIcon = { DiaryIcon(R.drawable.ic_map_pin) })
            }
            DropdownMenuItem({ Text(stringResource(R.string.entry_delete), color = MaterialTheme.colorScheme.error) },
                { open = false; delete() }, enabled = state.editable && !offline,
                leadingIcon = { DiaryIcon(R.drawable.ic_trash_2) })
        }
    }
}

@Composable
private fun EntryEmpty(problem: EntryProblem?, actions: EntryActions) {
    val fill = Modifier.fillMaxSize()
    when (problem) {
        null -> DiaryLoading(fill)
        EntryProblem.Guest -> DiaryMessage(R.drawable.ic_lock, R.string.entry_guest, R.string.diary_guest_hint,
            fill, R.string.diary_sign_in, action = actions.signIn)
        EntryProblem.Missing -> DiaryMessage(R.drawable.ic_book_open, R.string.entry_missing, R.string.entry_denied,
            fill, R.string.entry_return, action = actions.back)
        EntryProblem.Offline -> DiaryMessage(R.drawable.ic_book_open, R.string.entry_offline, R.string.entry_no_cache,
            fill, R.string.entry_return, action = actions.back)
        EntryProblem.Failed -> DiaryMessage(R.drawable.ic_book_open, R.string.entry_error, R.string.entry_no_cache,
            fill, R.string.diary_retry, action = actions.retry)
    }
}

@Composable
private fun EntryBody(
    state: EntryUi, actions: EntryActions, gallery: () -> Unit, map: () -> Unit,
    photo: @Composable (Int, Modifier, Boolean) -> Unit, track: @Composable (UUID) -> Track?, scroll: ScrollState,
) {
    val entry = requireNotNull(state.entry)
    val colors = SoundScapeTheme.colors
    val styles = MaterialTheme.typography
    Column(Modifier.fillMaxSize().wrapContentWidth().widthIn(max = 560.dp).fillMaxWidth()
        .verticalScroll(scroll).padding(vertical = 16.dp)) {
        state.notice?.let {
            DiaryNotice(it, actions.retry, Modifier.padding(horizontal = 16.dp))
            Spacer(Modifier.height(12.dp))
        }
        if (entry.photos.isNotEmpty()) {
            photo(0, Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(224.dp)
                .clip(MaterialTheme.shapes.medium).clickable(onClick = gallery), false)
            Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                DiaryIcon(R.drawable.ic_images, modifier = Modifier.size(18.dp), tint = colors.textMuted)
                Text(androidx.compose.ui.res.pluralStringResource(R.plurals.entry_photos, entry.photos.size,
                    entry.photos.size), Modifier.weight(1f).padding(start = 8.dp), style = styles.bodySmall,
                    color = colors.textMuted)
                TextButton(gallery) { Text(stringResource(R.string.entry_gallery), style = styles.labelSmall) }
            }
            Spacer(Modifier.height(12.dp))
        }
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            EntryDetails(entry, map)
            HorizontalDivider(color = colors.outline)
            EntryMusic(entry, state.playing, actions.play, track)
        }
    }
}

@Composable
private fun EntryMusic(
    entry: DiaryEntry, playing: UUID?, play: (Track) -> Unit, track: @Composable (UUID) -> Track?,
) {
    val colors = SoundScapeTheme.colors
    val styles = MaterialTheme.typography
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.entry_music), Modifier.weight(1f), style = styles.titleMedium,
                color = colors.text)
            Text(androidx.compose.ui.res.pluralStringResource(R.plurals.entry_tracks, entry.trackIds.size,
                entry.trackIds.size), style = styles.bodySmall, color = colors.textMuted)
        }
        entry.trackIds.forEach { id -> EntryTrack(track(id), playing == id, play) }
        if (entry.visibility == Visibility.PRIVATE) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DiaryIcon(R.drawable.ic_shield_check, modifier = Modifier.size(16.dp), tint = colors.textMuted)
                Text(stringResource(R.string.entry_private), style = styles.bodySmall, color = colors.textMuted)
            }
        }
    }
}

@Composable
private fun EntryDetails(entry: DiaryEntry, map: () -> Unit) {
    val colors = SoundScapeTheme.colors
    val styles = MaterialTheme.typography
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(entry.date.format(diaryDate), Modifier.weight(1f), style = styles.bodySmall, color = colors.textMuted)
        DiaryVisibility(entry.visibility)
    }
    Text(entry.title, style = styles.headlineSmall, color = colors.text)
    Row(Modifier.fillMaxWidth().clickable(enabled = entry.coordinates != null, onClick = map),
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        DiaryIcon(R.drawable.ic_map_pin)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(entry.locationName ?: stringResource(R.string.entry_place),
                style = styles.labelLarge, color = colors.text)
            if (entry.coordinates != null) Text(stringResource(R.string.entry_place_map),
                style = styles.bodySmall, color = colors.textMuted)
            if (entry.musicPinId != null) Text(stringResource(R.string.entry_pin),
                style = styles.bodySmall, color = colors.textMuted)
        }
        if (entry.coordinates != null) DiaryIcon(R.drawable.ic_chevron_right, tint = colors.textMuted)
    }
    entry.body?.takeIf(String::isNotBlank)?.let {
        HorizontalDivider(color = colors.outline)
        Text(stringResource(R.string.entry_body), style = styles.titleMedium, color = colors.text)
        Text(it, Modifier.padding(vertical = 10.dp), style = styles.bodyMedium, color = colors.text)
    }
}

@Composable
private fun EntryTrack(track: Track?, playing: Boolean, play: (Track) -> Unit) {
    val colors = SoundScapeTheme.colors
    Surface(color = colors.surface, shape = MaterialTheme.shapes.medium) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(track?.title ?: stringResource(R.string.home_recording_unavailable),
                    style = MaterialTheme.typography.labelLarge, color = colors.text)
                if (track != null) Text(artistLinks(track.id, track.artist),
                    style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
            }
            if (track != null) {
                val external = track.availability == TrackAvailability.EXTERNAL_ONLY
                val icon = when {
                    external -> R.drawable.ic_external_link
                    playing -> R.drawable.ic_pause
                    else -> R.drawable.ic_play
                }
                DiaryIconButton(icon, when {
                    external -> R.string.map_external
                    playing -> R.string.entry_pause
                    else -> R.string.map_play
                }) { play(track) }
            }
        }
    }
}

@Composable
private fun EntryGallery(count: Int, close: () -> Unit, photo: @Composable (Int, Modifier, Boolean) -> Unit) {
    var index by rememberSaveable(count) { androidx.compose.runtime.mutableIntStateOf(0) }
    val colors = SoundScapeTheme.colors
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(56.dp).background(colors.surface),
            verticalAlignment = Alignment.CenterVertically) {
            DiaryIconButton(R.drawable.ic_x, R.string.diary_back, close)
            Text(stringResource(R.string.entry_photos), Modifier.weight(1f), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 16.sp), color = colors.text)
            Text(stringResource(R.string.entry_index, index + 1, count), Modifier.padding(end = 12.dp),
                style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
        }
        photo(index, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp, vertical = 32.dp)
            .clip(MaterialTheme.shapes.large)
            .background(colors.surface), true)
        Row(Modifier.background(colors.surface).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SoundScapeButton(stringResource(R.string.entry_previous), { index-- }, Modifier.weight(1f),
                SoundScapeButtonVariant.Outlined, enabled = index > 0, outlineColor = colors.outline)
            SoundScapeButton(stringResource(R.string.entry_next), { index++ }, Modifier.weight(1f),
                SoundScapeButtonVariant.Outlined, enabled = index < count - 1, outlineColor = colors.outline)
        }
    }
}

@Composable
private fun DeletePrompt(status: EntryDeletion, delete: () -> Unit, cancel: () -> Unit) {
    val busy = status == EntryDeletion.Busy
    val failed = status == EntryDeletion.Failed
    val title = when {
        busy -> R.string.entry_deleting
        failed -> R.string.entry_failed
        else -> R.string.entry_confirm
    }
    val colors = SoundScapeTheme.colors
    Dialog(onDismissRequest = { if (!busy) cancel() }) {
        Surface(color = colors.surface, shape = MaterialTheme.shapes.large) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Box(Modifier.size(60.dp).background(colors.primarySoft, MaterialTheme.shapes.medium),
                    contentAlignment = Alignment.Center) {
                    if (busy) CircularProgressIndicator() else DiaryIcon(R.drawable.ic_trash_2)
                }
                Text(stringResource(title), style = MaterialTheme.typography.titleMedium, color = colors.text,
                    textAlign = TextAlign.Center)
                Text(stringResource(if (failed) R.string.entry_failed_hint else R.string.entry_warning),
                    style = MaterialTheme.typography.bodySmall, color = colors.textMuted, textAlign = TextAlign.Center)
                if (busy || failed) {
                    SoundScapeButton(stringResource(if (failed) R.string.diary_retry else R.string.entry_deleting),
                        delete, Modifier.fillMaxWidth(), SoundScapeButtonVariant.Secondary, enabled = !busy)
                } else {
                    OutlinedButton(delete, Modifier.fillMaxWidth().height(48.dp), shape = MaterialTheme.shapes.medium,
                        border = androidx.compose.foundation.BorderStroke(1.dp, colors.danger),
                        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                            containerColor = colors.danger.copy(alpha = 0.08f), contentColor = colors.danger)) {
                        Text(stringResource(R.string.entry_delete))
                    }
                }
                if (!busy) TextButton(cancel) { Text(stringResource(R.string.entry_cancel), color = colors.textMuted) }
            }
        }
    }
}
