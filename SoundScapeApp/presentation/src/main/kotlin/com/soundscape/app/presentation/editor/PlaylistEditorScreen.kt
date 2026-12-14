package com.soundscape.app.presentation.editor

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import com.soundscape.app.presentation.generation.JourneyDragState
import com.soundscape.app.presentation.haptics.rememberReorderHaptics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTypography
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.playlist.PlaylistIcon
import com.soundscape.app.presentation.playlist.PlaylistIconButton

private const val CHEVRON_UP_ROTATION = 180f

enum class EditorPhase { Loading, Ready, Saving, Queued, SaveFailed, LoadFailed, Forbidden, SignIn, Conflict }

data class EditorScreenState(
    val form: PlaylistEditorForm,
    val phase: EditorPhase,
    val editing: Boolean,
    val changed: Boolean,
    val hasCover: Boolean,
    val offline: Boolean,
    val coverNeedsNetwork: Boolean,
    val locked: Boolean = false,
    val canRetryQueued: Boolean = false,
)

data class EditorActions(
    val back: () -> Unit,
    val update: (PlaylistInput) -> Unit,
    val cover: () -> Unit,
    val addTracks: () -> Unit,
    val remove: (Int) -> Unit,
    val move: (Int, Int) -> Unit,
    val save: () -> Unit,
    val reload: () -> Unit,
    val signIn: () -> Unit,
)

@Composable
fun PlaylistEditorScreen(
    state: EditorScreenState,
    actions: EditorActions,
    artwork: @Composable (Modifier) -> Unit,
) {
    val colors = SoundScapeTheme.colors
    val scroll = rememberScrollState()
    val haptics = rememberReorderHaptics()
    val drag = remember(scroll, haptics) { JourneyDragState(scroll, haptics) }
    val editable = state.phase in editablePhases && !state.locked
    Column(Modifier.fillMaxSize().background(colors.background), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.weight(1f).fillMaxWidth().onGloballyPositioned {
            drag.viewportTop = it.positionInRoot().y
            drag.viewportHeight = it.size.height
        }.verticalScroll(scroll),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(start = 14.dp, top = 4.dp, bottom = 4.dp)) {
                    PlaylistIconButton(R.drawable.ic_ss03_chevron_left, stringResource(R.string.playlist_editor_back),
                        actions.back, fill = colors.surfaceAlt, tint = colors.text, visualSize = 44.dp)
                }
                if (state.phase in formPhases) {
                    EditorBanner(state)
                    EditorArtwork(state.hasCover, editable, actions.cover, artwork)
                    EditorFields(state.form.input, editable, actions.update)
                    EditorTracks(state.form, editable, actions, drag)
                } else {
                    EditorUnavailable(state.phase, actions)
                }
            }
        }
        if (state.phase in formPhases) {
            Surface(color = colors.surface, modifier = Modifier.fillMaxWidth()) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center) {
                    val enabled = state.canRetryQueued || (editable && state.form.valid && saveChanges(state))
                    EditorButton(saveLabel(state), actions.save, Modifier.widthIn(max = 608.dp).fillMaxWidth(),
                        enabled && !drag.active)
                }
            }
        }
    }
}

private fun saveChanges(state: EditorScreenState) = !state.editing || state.changed

private val editablePhases = setOf(EditorPhase.Ready, EditorPhase.SaveFailed)
private val formPhases = editablePhases + setOf(EditorPhase.Saving, EditorPhase.Queued, EditorPhase.Conflict)

private fun saveLabel(state: EditorScreenState): Int = when {
    state.phase == EditorPhase.Saving -> R.string.playlist_editor_saving
    state.phase == EditorPhase.Queued -> R.string.playlist_editor_queued
    state.offline -> R.string.playlist_editor_save_local
    state.phase == EditorPhase.SaveFailed -> R.string.playlist_editor_retry
    state.editing -> R.string.playlist_editor_save
    else -> R.string.playlist_editor_create
}

@Composable
private fun EditorArtwork(
    hasCover: Boolean,
    enabled: Boolean,
    change: () -> Unit,
    artwork: @Composable (Modifier) -> Unit,
) {
    val colors = SoundScapeTheme.colors
    val labelId = if (hasCover) R.string.playlist_editor_cover_edit else R.string.playlist_editor_cover_add
    val label = stringResource(labelId)
    Column(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(152.dp).clip(RoundedCornerShape(14.dp)).background(colors.surfaceAlt)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = change),
            contentAlignment = Alignment.Center) {
            PlaylistIcon(R.drawable.ic_image_plus, null, colors.primary, size = 32.dp)
            artwork(Modifier.matchParentSize())
        }
        Row(Modifier.heightIn(min = 44.dp).clickable(enabled = enabled, role = Role.Button, onClick = change)
            .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            PlaylistIcon(R.drawable.ic_image_plus, null, colors.primary, size = 16.dp)
            Text(label, color = colors.primary, style = SoundScapeTypography.bodySmall)
        }
    }
}

@Composable
private fun EditorFields(input: PlaylistInput, editable: Boolean, update: (PlaylistInput) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        EditorTextField(input.title, R.string.playlist_editor_name, R.string.playlist_editor_name_hint, editable) {
            update(input.copy(title = it))
        }
        EditorTextField(input.description.orEmpty(), R.string.playlist_editor_desc, R.string.playlist_editor_desc_hint,
            editable, multiline = true) { update(input.copy(description = it)) }
        EditorVisibility(input.visibility, editable) { update(input.copy(visibility = it)) }
    }
}

@Composable
internal fun EditorTextField(
    value: String, label: Int, hint: Int, enabled: Boolean, multiline: Boolean = false, change: (String) -> Unit,
) {
    val colors = SoundScapeTheme.colors
    val description = stringResource(label)
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(description, color = colors.text, style = SoundScapeTypography.labelLarge)
        EditorFieldSurface {
            BasicTextField(value, change, enabled = enabled, singleLine = !multiline,
                textStyle = SoundScapeTypography.bodyMedium.copy(color = colors.text),
                cursorBrush = SolidColor(colors.primary),
                modifier = Modifier.semantics { contentDescription = description },
                decorationBox = { field ->
                    Box(Modifier.fillMaxWidth().heightIn(min = if (multiline) 92.dp else 48.dp)
                        .padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) Text(stringResource(hint), color = colors.textMuted,
                            style = SoundScapeTypography.bodyMedium)
                        field()
                    }
                })
        }
    }
}

@Composable
private fun EditorVisibility(value: Visibility, enabled: Boolean, change: (Visibility) -> Unit) {
    val colors = SoundScapeTheme.colors
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.playlist_editor_visibility), color = colors.text,
            style = SoundScapeTypography.labelLarge)
        Box {
            EditorFieldSurface {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .clickable(enabled = enabled, role = Role.Button) { expanded = true }
                    .padding(start = 12.dp, end = 32.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(value.editorLabel()), Modifier.weight(1f), color = colors.text,
                        style = SoundScapeTypography.bodyMedium)
                    PlaylistIcon(R.drawable.ic_chevron_down, null, colors.textMuted,
                        Modifier.rotate(CHEVRON_UP_ROTATION), size = 18.dp)
                }
            }
            DropdownMenu(expanded, { expanded = false }, containerColor = colors.surface) {
                Visibility.entries.forEach { option ->
                    DropdownMenuItem(text = { Text(stringResource(option.editorLabel())) }, onClick = {
                        expanded = false
                        change(option)
                    })
                }
            }
        }
        Text(stringResource(value.editorHint()), color = colors.textMuted, style = SoundScapeTypography.bodySmall)
    }
}

private fun Visibility.editorLabel() = when (this) {
    Visibility.PRIVATE -> R.string.playlist_editor_private
    Visibility.UNLISTED -> R.string.playlist_editor_unlisted
    Visibility.PUBLIC -> R.string.playlist_editor_public
}

private fun Visibility.editorHint() = when (this) {
    Visibility.PRIVATE -> R.string.playlist_editor_private_hint
    Visibility.UNLISTED -> R.string.playlist_editor_unlisted_hint
    Visibility.PUBLIC -> R.string.playlist_editor_public_hint
}

@Composable
private fun EditorFieldSurface(content: @Composable () -> Unit) {
    val colors = SoundScapeTheme.colors
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp), color = colors.surface,
        border = BorderStroke(1.dp, colors.outline), content = content)
}
