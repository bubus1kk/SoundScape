package com.soundscape.app.navigation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.soundscape.app.R
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTypography
import com.soundscape.app.playback.FullPlayerMenuRow
import com.soundscape.app.playback.PlayerActionSheet
import com.soundscape.app.presentation.R as Art
import java.util.UUID

@Composable
internal fun PlayerPlaylistSheet(
    picker: PlayerPicker, model: PlayerPlaylistViewModel, offline: Boolean,
    signIn: () -> Unit, open: (UUID) -> Unit,
) {
    val colors = SoundScapeTheme.colors
    PlayerActionSheet(picker.track, R.string.full_player_add_playlist, model::close) {
        when {
            picker.saved != null -> {
                Text(stringResource(R.string.player_playlist_saved, picker.saved.title), color = colors.text)
                Button(onClick = { model.close(); open(picker.saved.id) }) {
                    Text(stringResource(R.string.player_playlist_open))
                }
            }
            picker.busy -> LinearProgressIndicator(Modifier.fillMaxWidth())
            picker.notice == R.string.full_player_sign_in -> FullPlayerMenuRow(
                Art.drawable.ic_ss03_lock_keyhole, R.string.full_player_login,
            ) { model.close(); signIn() }
            offline -> Text(stringResource(R.string.player_playlist_offline), color = colors.textMuted)
            else -> PlaylistChoices(picker, model)
        }
    }
}

@Composable
private fun PlaylistChoices(picker: PlayerPicker, model: PlayerPlaylistViewModel) {
    val colors = SoundScapeTheme.colors
    picker.notice?.let { notice ->
        Text(stringResource(notice), color = colors.text, style = SoundScapeTypography.bodyMedium)
        if (notice == R.string.player_playlist_failed || notice == R.string.player_playlist_denied) {
            TextButton(onClick = { if (picker.pending != null) model.retry() else model.load() }) {
                Text(stringResource(R.string.player_playlist_retry))
            }
        }
    }
    if (picker.pending != null) return
    if (picker.choices.isEmpty() && picker.notice == null && picker.next == null) {
        Text(stringResource(R.string.player_playlist_empty), color = colors.textMuted)
    }
    val title = picker.draftTitle
    if (title != null) {
        OutlinedTextField(title, model::editTitle, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.player_playlist_name)) })
        Button(onClick = model::create, enabled = title.isNotBlank()) {
            Text(stringResource(R.string.player_playlist_create))
        }
        TextButton(onClick = { model.editTitle(null) }) { Text(stringResource(R.string.full_player_cancel)) }
    } else {
        FullPlayerMenuRow(Art.drawable.ic_ss05_list_plus, R.string.player_playlist_new) { model.editTitle("") }
        picker.choices.forEach { list ->
            Text(list.title, Modifier.fillMaxWidth().heightIn(min = 52.dp)
                .clickable(role = Role.Button) { model.select(list.id) }.padding(12.dp),
                color = colors.text, style = SoundScapeTypography.bodyMedium)
        }
        if (picker.next != null) TextButton(onClick = model::load) {
            Text(stringResource(R.string.player_playlist_more))
        }
    }
}
