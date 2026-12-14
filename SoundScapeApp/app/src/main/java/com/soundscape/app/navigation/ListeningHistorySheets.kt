package com.soundscape.app.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.presentation.R

private const val HISTORY_SCRIM_OPACITY = 0.62f
private const val LIGHT_SURFACE_LUMINANCE = 0.5f

@Composable
internal fun HistorySettingsSheet(enabled: Boolean, close: () -> Unit, toggle: (Boolean) -> Unit, clear: () -> Unit) {
    val colors = SoundScapeTheme.colors
    HistorySheet("Управление историей", close) {
        Row(Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Сохранять историю", style = MaterialTheme.typography.labelLarge)
                Text("Записывать новые прослушивания на этом устройстве",
                    style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
            }
            Switch(enabled, toggle, colors = SwitchDefaults.colors(
                checkedTrackColor = colors.primary, checkedThumbColor = colors.onPrimary,
            ))
        }
        HorizontalDivider(color = colors.outline)
        HistorySheetAction(R.drawable.ic_trash_2, "Очистить историю", colors.danger, action = clear)
        HistorySheetFootnote("Выключение записи не удаляет сохранённые прослушивания.")
    }
}

@Composable
internal fun HistoryActionsSheet(
    row: HistoryRow, close: () -> Unit, play: () -> Unit, artist: (() -> Unit)? = null, delete: () -> Unit) {
    val colors = SoundScapeTheme.colors
    val subtitle = listOfNotNull(row.track.artist, historyPlayedAt(row)).joinToString(" · ")
    val title = row.track.title ?: stringResource(com.soundscape.app.R.string.history_unknown_track)
    HistorySheet(title, close, subtitle) {
        HistorySheetAction(R.drawable.ic_play, "Воспроизвести повторно", colors.text,
            enabled = row.availability != TrackAvailability.EXTERNAL_ONLY) { close(); play() }
        HistorySheetAction(R.drawable.ic_user, "Перейти к исполнителю", colors.text, enabled = artist != null) {
            close()
            artist?.invoke()
        }
        HistorySheetAction(R.drawable.ic_trash_2, "Удалить из истории", colors.danger) { close(); delete() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistorySheet(
    title: String,
    close: () -> Unit,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = SoundScapeTheme.colors
    val scrim = if (colors.background.luminance() > LIGHT_SURFACE_LUMINANCE) colors.text else Color.Black
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), containerColor = colors.surface,
        contentColor = colors.text, scrimColor = scrim.copy(alpha = HISTORY_SCRIM_OPACITY), dragHandle = {
            Box(Modifier.padding(top = 10.dp, bottom = 8.dp).size(width = 36.dp, height = 4.dp)
                .background(colors.outline, RoundedCornerShape(2.dp)))
        }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    if (subtitle != null) {
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.textMuted,
                            modifier = Modifier.padding(top = 8.dp))
                    }
                }
                IconButton(close) { HistoryIcon(R.drawable.ic_x, "Закрыть") }
            }
            HorizontalDivider(color = colors.outline)
            content()
        }
    }
}

@Composable
private fun HistorySheetAction(icon: Int, label: String, tint: Color, enabled: Boolean = true, action: () -> Unit) {
    val color = if (enabled) tint else SoundScapeTheme.colors.textMuted
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).clickable(enabled = enabled, role = Role.Button, onClick = action)
        .padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), null, Modifier.size(24.dp), tint = color)
        Text(label, color = color, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun HistorySheetFootnote(label: String) {
    Text(label, Modifier.padding(top = 20.dp, bottom = 32.dp),
        color = SoundScapeTheme.colors.textMuted, style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun HistoryClearDialog(cancel: () -> Unit, clear: () -> Unit) {
    val colors = SoundScapeTheme.colors
    Dialog(cancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.padding(horizontal = 20.dp).widthIn(max = 329.dp).fillMaxWidth(),
            shape = RoundedCornerShape(17.dp), color = colors.surface, contentColor = colors.text,
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 15.dp, vertical = 24.dp)) {
                Text("Очистить всю историю?", Modifier.padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.titleMedium)
                Text("Записи истории будут удалены с этого устройства. Музыка и плейлисты останутся без изменений.",
                    Modifier.padding(start = 4.dp, top = 24.dp, end = 4.dp, bottom = 36.dp),
                    color = colors.textMuted, style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                    Button(cancel, Modifier.weight(1f).heightIn(min = 48.dp), shape = RoundedCornerShape(11.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primarySoft, contentColor = colors.text,
                        )) { Text("Отмена") }
                    Button(clear, Modifier.weight(1f).heightIn(min = 48.dp), shape = RoundedCornerShape(11.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.danger, contentColor = colors.surface,
                        )) { Text("Очистить") }
                }
            }
        }
    }
}
