package com.soundscape.app.presentation.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.presentation.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryCreateSheet(createPlaylist: (() -> Unit)? = null, close: () -> Unit) {
    val colors = SoundScapeTheme.colors
    ModalBottomSheet(onDismissRequest = close, containerColor = colors.surface) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.library_create), Modifier.weight(1f), color = colors.text,
                    style = MaterialTheme.typography.titleMedium)
                LibraryIconButton(R.drawable.ic_x, stringResource(R.string.library_close), close)
            }
            LibraryCreationOption(R.drawable.ic_list_music, R.string.library_create_playlist,
                R.string.library_create_playlist_description, createPlaylist)
            LibraryCreationOption(R.drawable.ic_route, R.string.library_create_journey,
                R.string.library_create_journey_description)
        }
    }
}

@Composable
private fun LibraryCreationOption(icon: Int, title: Int, description: Int, open: (() -> Unit)? = null) {
    val colors = SoundScapeTheme.colors
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.background)
        .clickable(enabled = open != null, role = Role.Button) { open?.invoke() }.padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), null, Modifier.size(24.dp), tint = colors.textMuted)
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(stringResource(title), color = colors.textMuted, style = MaterialTheme.typography.labelLarge)
            Text(stringResource(description), color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun LibraryPlaylistMenu(
    item: LibraryItem.Playlist,
    offline: Boolean,
    close: () -> Unit,
    open: () -> Unit,
    edit: (() -> Unit)? = null,
    mutate: (LibraryMutation) -> Unit,
) {
    val colors = SoundScapeTheme.colors
    LibraryMenuDialog(item.title, close) {
        LibraryMenuOption(R.drawable.ic_list_music, R.string.library_open, true, action = open)
        if (item.saved) {
            LibraryMenuOption(R.drawable.ic_ss02_copy, R.string.library_copy, !offline) {
                mutate(LibraryMutation.Copy)
            }
        } else {
            LibraryMenuOption(R.drawable.ic_ss02_pencil, R.string.library_edit, edit != null) { edit?.invoke() }
        }
        LibraryMenuOption(R.drawable.ic_ss02_share_2, R.string.library_share)
        if (item.saved) {
            LibraryMenuOption(R.drawable.ic_x, R.string.library_unsave, !offline) {
                mutate(LibraryMutation.Unsave)
            }
        } else {
            LibraryMenuOption(R.drawable.ic_trash_2, R.string.library_delete, danger = true)
        }
        Text(stringResource(R.string.library_access_note), Modifier.padding(top = 8.dp),
            style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
    }
}

@Composable
internal fun LibraryMenuDialog(title: String, close: () -> Unit, content: @Composable () -> Unit) {
    val colors = SoundScapeTheme.colors
    Dialog(onDismissRequest = close) {
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = colors.surface) {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
                Text(title, color = colors.text, style = MaterialTheme.typography.titleMedium)
                HorizontalDivider(Modifier.padding(top = 12.dp, bottom = 6.dp), color = colors.surfaceAlt)
                content()
            }
        }
    }
}

@Composable
internal fun LibraryMenuOption(icon: Int?, title: Int, enabled: Boolean = false, danger: Boolean = false,
    action: () -> Unit = {}) {
    val colors = SoundScapeTheme.colors
    val color = when {
        !enabled -> colors.textMuted
        danger -> colors.danger
        else -> colors.text
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = action),
        horizontalArrangement = Arrangement.spacedBy(15.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) Icon(painterResource(icon), null, Modifier.size(22.dp), tint = color)
        Text(stringResource(title), color = color, style = MaterialTheme.typography.bodyMedium)
    }
}
