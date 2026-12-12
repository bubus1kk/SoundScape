package com.soundscape.app.presentation.editor

import com.soundscape.app.presentation.haptics.rememberReorderHaptics

import android.icu.text.PluralRules
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.theme.SoundScapePalettes
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTypography
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.playlist.PlaylistIcon
import com.soundscape.app.presentation.playlist.PlaylistIconButton
import java.util.Locale
import kotlin.math.roundToInt

private val atlasEditorPanel = Color(0xFFDCE6F5)
private val atlasError = Color(0xFFFFF0EB)
private val russianCounts = PluralRules.forLocale(Locale.forLanguageTag("ru"))

@Composable
internal fun EditorButton(label: Int, click: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val colors = SoundScapeTheme.colors
    Surface(onClick = click, enabled = enabled, modifier = modifier, shape = RoundedCornerShape(10.dp),
        color = if (enabled) colors.primary else colors.playerTrack) {
        Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center) {
            Text(stringResource(label), color = if (enabled) colors.onPrimary else colors.textMuted,
                style = SoundScapeTypography.labelLarge)
        }
    }
}

@Composable
internal fun EditorTracks(form: PlaylistEditorForm, enabled: Boolean, actions: EditorActions) {
    val colors = SoundScapeTheme.colors
    val panel = if (colors == SoundScapePalettes.AtlasLight) atlasEditorPanel else colors.primarySoft
    val ids = form.input.trackIds
    Column(Modifier.fillMaxWidth().background(panel, RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
        .padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.playlist_editor_tracks), color = colors.text,
                    style = SoundScapeTypography.titleMedium)
                Text(editorTrackCount(ids.size), color = colors.textMuted, style = SoundScapeTypography.bodySmall)
            }
            Surface(onClick = actions.addTracks, enabled = enabled, shape = RoundedCornerShape(10.dp),
                color = colors.surface) {
                Row(Modifier.widthIn(min = 113.dp).heightIn(min = 44.dp).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
                    PlaylistIcon(R.drawable.ic_plus, null, colors.primary, size = 16.dp)
                    Text(stringResource(R.string.playlist_editor_add), color = colors.primary,
                        style = SoundScapeTypography.bodySmall)
                }
            }
        }
        if (ids.isEmpty()) {
            Column(Modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(14.dp)).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                PlaylistIcon(R.drawable.ic_list_music, null, colors.primary)
                Text(stringResource(R.string.playlist_editor_empty), color = colors.text,
                    style = SoundScapeTypography.labelLarge)
                Text(stringResource(R.string.playlist_editor_empty_hint), color = colors.textMuted,
                    style = SoundScapeTypography.bodySmall)
            }
        }
        ids.forEachIndexed { index, id ->
            key(index, id) { EditorTrackRow(form.tracks[id], index, ids.lastIndex, enabled, actions) }
        }
    }
}

@Composable
private fun EditorTrackRow(track: EditorTrack?, index: Int, last: Int, enabled: Boolean, actions: EditorActions) {
    val colors = SoundScapeTheme.colors
    val title = track?.title ?: stringResource(R.string.playlist_editor_unknown_track)
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        EditorTrackArtwork()
        Column(Modifier.weight(1f)) {
            Text(title, color = colors.text, style = SoundScapeTypography.labelLarge)
            track?.artist?.let { Text(it, color = colors.textMuted, style = SoundScapeTypography.bodySmall) }
        }
        EditorDragHandle(title, index, last, enabled, actions.move)
        PlaylistIconButton(R.drawable.ic_x, stringResource(R.string.playlist_editor_remove, title),
            { actions.remove(index) }, enabled = enabled, size = 18.dp)
    }
}

@Composable
internal fun EditorTrackArtwork() {
    val colors = SoundScapeTheme.colors
    Box(Modifier.size(48.dp).background(colors.surfaceAlt, RoundedCornerShape(9.dp)),
        contentAlignment = Alignment.Center) {
        PlaylistIcon(R.drawable.ic_music, null, colors.primary, size = 20.dp)
    }
}

@Composable
private fun EditorDragHandle(title: String, index: Int, last: Int, enabled: Boolean, move: (Int, Int) -> Unit) {
    val latestMove = rememberUpdatedState(move)
    val rowHeight = with(LocalDensity.current) { 66.dp.toPx() }
    val up = stringResource(R.string.playlist_editor_move_up)
    val down = stringResource(R.string.playlist_editor_move_down)
    val haptics = rememberReorderHaptics()
    val drag = if (enabled) Modifier.pointerInput(index, last, rowHeight, haptics) {
        var distance = 0f
        fun target() = (index + (distance / rowHeight).roundToInt()).coerceIn(0, last)
        detectDragGestures(onDragStart = {
            distance = 0f
            haptics.grab(index)
        }, onDragEnd = {
            val to = target()
            haptics.release()
            if (to != index) latestMove.value(index, to)
        }, onDragCancel = haptics::release) { change, amount ->
            change.consume()
            distance += amount.y
            haptics.moveTo(target())
        }
    } else Modifier
    Box(Modifier.size(48.dp).then(drag).semantics {
        if (enabled) customActions = buildList {
            if (index > 0) add(CustomAccessibilityAction(up) { move(index, index - 1); true })
            if (index < last) add(CustomAccessibilityAction(down) { move(index, index + 1); true })
        }
    }, contentAlignment = Alignment.Center) {
        PlaylistIcon(R.drawable.ic_grip_vertical, stringResource(R.string.playlist_editor_reorder, title),
            SoundScapeTheme.colors.textMuted, size = 20.dp)
    }
}

@Composable
internal fun editorTrackCount(count: Int): String {
    val label = when (russianCounts.select(count.toDouble())) {
        "one" -> R.string.playlist_editor_count_one
        "few" -> R.string.playlist_editor_count_few
        else -> R.string.playlist_editor_count_many
    }
    return stringResource(label, count)
}

@Composable
internal fun EditorBanner(state: EditorScreenState) {
    val cover = R.string.playlist_editor_cover_online.takeIf { state.coverNeedsNetwork }
    when {
        state.phase == EditorPhase.SaveFailed -> EditorNotice(R.drawable.ic_alert, R.string.playlist_editor_error,
            R.string.playlist_editor_error_hint, error = true)
        state.phase == EditorPhase.Saving ->
            EditorNotice(R.drawable.ic_ss03_loader_circle, R.string.playlist_editor_saving)
        state.phase == EditorPhase.Queued -> EditorNotice(R.drawable.ic_ss04_clock_3, R.string.playlist_editor_queued,
            cover ?: R.string.playlist_editor_queued_hint)
        state.offline -> EditorNotice(R.drawable.ic_offline, R.string.playlist_editor_offline,
            cover ?: R.string.playlist_editor_offline_hint)
    }
}

@Composable
internal fun EditorNotice(icon: Int, title: Int, subtitle: Int? = null, error: Boolean = false) {
    val colors = SoundScapeTheme.colors
    val fill = when {
        !error -> colors.surfaceAlt
        colors == SoundScapePalettes.AtlasLight -> atlasError
        else -> colors.danger.copy(alpha = 0.12f)
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 2.dp, bottom = 10.dp)
        .heightIn(min = 64.dp).background(fill, RoundedCornerShape(12.dp)).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        PlaylistIcon(icon, null, if (error) colors.danger else colors.primary)
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(stringResource(title), color = if (error) colors.danger else colors.text,
                style = SoundScapeTypography.bodySmall)
            subtitle?.let { Text(stringResource(it), color = colors.textMuted, style = SoundScapeTypography.bodySmall) }
        }
    }
}

@Composable
internal fun EditorUnavailable(phase: EditorPhase, actions: EditorActions) {
    when (phase) {
        EditorPhase.Loading -> EditorNotice(R.drawable.ic_ss03_loader_circle, R.string.playlist_editor_loading)
        EditorPhase.Forbidden -> EditorNotice(R.drawable.ic_ss03_lock_keyhole, R.string.playlist_editor_forbidden)
        EditorPhase.SignIn -> {
            EditorNotice(R.drawable.ic_ss03_lock_keyhole, R.string.playlist_editor_sign_in,
                R.string.playlist_editor_sign_in_hint)
            EditorButton(R.string.playlist_editor_sign_in_action, actions.signIn, Modifier.padding(16.dp))
        }
        else -> {
            EditorNotice(R.drawable.ic_cloud_off, R.string.playlist_editor_load_error, error = true)
            EditorButton(R.string.playlist_editor_load_retry, actions.reload, Modifier.padding(16.dp))
        }
    }
}
