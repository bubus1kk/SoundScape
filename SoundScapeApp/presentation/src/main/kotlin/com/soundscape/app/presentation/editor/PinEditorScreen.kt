package com.soundscape.app.presentation.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTopBarShape
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTypography
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.playlist.PlaylistIcon
import com.soundscape.app.presentation.playlist.PlaylistIconButton
import java.util.UUID

data class PinEditorScreenState(
    val input: LocalContentInput.Pin,
    val phase: EditorPhase,
    val editing: Boolean,
    val editable: Boolean,
    val offline: Boolean,
    val tracks: Map<UUID, EditorTrack>,
    val message: Int?,
) {
    val canAttemptSave get() = editable && (input.title.isNotBlank() || input.trackIds.isNotEmpty())
}

data class PinEditorActions(
    val back: () -> Unit,
    val edit: ((LocalContentInput.Pin) -> LocalContentInput.Pin) -> Unit,
    val coordinates: () -> Unit,
    val date: () -> Unit,
    val photos: () -> Unit,
    val tracks: () -> Unit,
    val visibility: () -> Unit,
    val save: () -> Unit,
    val retry: () -> Unit,
    val signIn: () -> Unit,
)

@Composable
fun PinEditorScreen(
    state: PinEditorScreenState,
    actions: PinEditorActions,
    photo: @Composable (MediaReference, Modifier) -> Unit,
) {
    val colors = SoundScapeTheme.colors
    Column(Modifier.fillMaxSize().background(colors.background), horizontalAlignment = Alignment.CenterHorizontally) {
        PinEditorHeader(state.editing, actions.back)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)) {
                if (state.phase in pinFormPhases) {
                    PinEditorFields(state, actions)
                    PinEditorAttachments(state, actions, photo)
                    PinVisibilityRow(state.input.visibility, state.editable, actions.visibility)
                }
                PinEditorStatus(state, actions)
            }
        }
        if (state.phase in pinFormPhases) {
            Surface(color = colors.surface, modifier = Modifier.fillMaxWidth()) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center) {
                    Column(Modifier.widthIn(max = 608.dp).fillMaxWidth()) {
                        state.message?.let { message ->
                            Text(stringResource(message), color = colors.danger,
                                style = SoundScapeTypography.bodySmall, modifier = Modifier.padding(bottom = 6.dp))
                        }
                        EditorButton(when {
                            state.offline -> R.string.playlist_editor_save_local
                            state.editing -> R.string.pin_save_edit
                            else -> R.string.pin_save
                        },
                            actions.save, Modifier.fillMaxWidth(), state.canAttemptSave)
                    }
                }
            }
        }
    }
}

@Composable
private fun PinEditorHeader(editing: Boolean, back: () -> Unit) {
    val colors = SoundScapeTheme.colors
    Box(Modifier.fillMaxWidth().heightIn(min = 56.dp).background(colors.surface, SoundScapeTopBarShape)
        .padding(horizontal = 10.dp)) {
        Box(Modifier.align(Alignment.CenterStart)) {
            PlaylistIconButton(R.drawable.ic_ss03_chevron_left, stringResource(R.string.playlist_editor_back),
                back, fill = colors.surface, tint = colors.text)
        }
        Text(stringResource(if (editing) R.string.pin_edit else R.string.pin_new),
            Modifier.align(Alignment.Center), color = colors.text, style = SoundScapeTypography.titleMedium)
        if (!editing) {
            Text(stringResource(R.string.pin_step), Modifier.align(Alignment.CenterEnd).padding(end = 6.dp),
                color = colors.textMuted, style = SoundScapeTypography.bodySmall)
        }
    }
}

@Composable
private fun PinEditorFields(state: PinEditorScreenState, actions: PinEditorActions) {
    val input = state.input
    val location = input.coordinates?.let { "%.5f, %.5f".format(java.util.Locale.ROOT, it.latitude, it.longitude) }
        ?: stringResource(R.string.pin_coordinates)
    PinEditorRow(location, R.drawable.ic_map_pin, state.editable, actions.coordinates, trailing = {
        Text(stringResource(R.string.pin_change), color = SoundScapeTheme.colors.primary,
            style = SoundScapeTypography.labelMedium)
    })
    EditorTextField(input.title, R.string.pin_title, R.string.pin_title_hint, state.editable) { title ->
        actions.edit { it.copy(title = title) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        EditorTextField(input.description.orEmpty(), R.string.playlist_editor_desc, R.string.pin_description_hint,
            state.editable, multiline = true) { description ->
            actions.edit { it.copy(description = description.ifBlank { null }) }
        }
        Text(stringResource(R.string.pin_description_help), color = SoundScapeTheme.colors.textMuted,
            style = SoundScapeTypography.bodySmall)
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        PinLabel(stringResource(R.string.pin_visit_date))
        PinEditorRow(input.visitDate?.toString() ?: stringResource(R.string.pin_date_hint),
            R.drawable.ic_ss12_calendar_days, state.editable, actions.date)
    }
}

@Composable
internal fun PinEditorRow(
    title: String, icon: Int, enabled: Boolean, click: () -> Unit,
    subtitle: String? = null,
    trailing: @Composable () -> Unit = {
        PlaylistIcon(R.drawable.ic_chevron_right, null, SoundScapeTheme.colors.textMuted, size = 18.dp)
    },
) {
    val colors = SoundScapeTheme.colors
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = colors.surface) {
        Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).clickable(enabled = enabled, onClick = click)
            .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).background(colors.surfaceAlt, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center) { PlaylistIcon(icon, null, colors.primary, size = 22.dp) }
            Column(Modifier.weight(1f)) {
                PinLabel(title)
                if (subtitle != null) Text(subtitle, color = colors.textMuted, style = SoundScapeTypography.bodySmall)
            }
            trailing()
        }
    }
}

@Composable
internal fun PinLabel(text: String) {
    Text(text, color = SoundScapeTheme.colors.text, style = SoundScapeTypography.labelLarge)
}

@Composable
private fun PinEditorStatus(state: PinEditorScreenState, actions: PinEditorActions) {
    val message = when (state.phase) {
        EditorPhase.Loading -> R.string.playlist_editor_loading
        EditorPhase.Saving -> R.string.pin_saving
        EditorPhase.SignIn -> R.string.playlist_editor_sign_in
        EditorPhase.Forbidden -> R.string.pin_forbidden
        EditorPhase.LoadFailed -> R.string.pin_load_failed
        EditorPhase.SaveFailed -> R.string.pin_save_failed
        else -> R.string.pin_offline.takeIf { state.offline }
    }
    if (message != null) PinLabel(stringResource(message))
    when (state.phase) {
        EditorPhase.SignIn -> TextButton(actions.signIn) {
            Text(stringResource(R.string.playlist_editor_sign_in_action))
        }
        EditorPhase.LoadFailed ->
            TextButton(actions.retry) { Text(stringResource(R.string.pin_retry)) }
        else -> Unit
    }
}

private val pinFormPhases = setOf(EditorPhase.Ready, EditorPhase.Saving,
    EditorPhase.SaveFailed)
