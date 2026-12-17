package com.soundscape.app.presentation.journey

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTopBarShape
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.JourneyRouteStatus
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.map.JourneyMap

@Composable
internal fun JourneyDetailContent(
    form: JourneyForm, busy: Boolean, notice: String?, apiKey: String, actions: JourneyActions,
) {
    val colors = SoundScapeTheme.colors
    Column(Modifier.fillMaxSize().background(colors.background), horizontalAlignment = Alignment.CenterHorizontally) {
        JourneyDetailToolbar(busy, actions)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        notice?.let { Text(it, Modifier.padding(8.dp), color = colors.primary) }
        Column(Modifier.widthIn(max = 680.dp).fillMaxWidth().weight(1f)
            .verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)) {
            JourneyDetailMap(form, apiKey)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { JourneyDetailInfo(form) }
            JourneyDetailDurations(form)
            JourneyDetailStops(form)
            JourneyDetailMusic(form, busy, actions)
            JourneyDetailPlayback(form, actions, busy)
        }
    }
}

@Composable
private fun JourneyDetailStops(form: JourneyForm) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Остановки маршрута", style = MaterialTheme.typography.titleMedium)
        if (form.savedRoute?.status == JourneyRouteStatus.NEEDS_EDIT || form.stops.any { it.point == null }) {
            Text("Некоторые остановки недоступны. Измените маршрут.")
        }
        form.stops.forEachIndexed { index, stop -> key(stop.stop) { JourneyDetailStop(index, stop) } }
    }
}

@Composable
private fun JourneyDetailMusic(form: JourneyForm, busy: Boolean, actions: JourneyActions) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        JourneyEditorHeading("Музыка путешествия",
            journeyEditorQuantity(form.tracks.size, "трек", "трека", "треков"))
        if (form.playlistUnavailable) Text("Плейлист недоступен. Проверьте сеть и откройте его снова.")
        form.tracks.forEachIndexed { index, track ->
            val playable = track.availability == TrackAvailability.IN_APP
            val external = actions.openExternal?.takeUnless { playable }?.let { open -> { open(track.id) } }
            JourneyDetailTrack(index, track, playable, !busy, external)
        }
    }
}

@Composable
private fun JourneyDetailToolbar(busy: Boolean, actions: JourneyActions) {
    val colors = SoundScapeTheme.colors
    var menu by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().background(colors.surface, SoundScapeTopBarShape),
        verticalAlignment = Alignment.CenterVertically) {
        IconButton(actions.back, enabled = !busy) {
            Icon(painterResource(R.drawable.ic_ss03_chevron_left), "Назад")
        }
        Text("Музыкальное путешествие", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box {
            IconButton({ menu = true }, enabled = !busy, modifier = Modifier.size(40.dp)) {
                Icon(painterResource(R.drawable.ic_ellipsis), "Действия путешествия")
            }
            DropdownMenu(menu, { menu = false }, shape = MaterialTheme.shapes.large, containerColor = colors.surface) {
                JourneyMenuItem("Редактировать путешествие", R.drawable.ic_ss02_pencil) { menu = false; actions.edit() }
                HorizontalDivider(color = colors.outline)
                JourneyMenuItem("Удалить путешествие", R.drawable.ic_trash_2, danger = true) {
                    menu = false
                    confirm = true
                }
                actions.share?.let { share ->
                    HorizontalDivider(color = colors.outline)
                    JourneyMenuItem("Поделиться", R.drawable.ic_share) { menu = false; share() }
                }
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Удалить путешествие?") },
        text = { Text("Связанный плейлист останется в медиатеке.") },
        confirmButton = { TextButton({ confirm = false; actions.delete() }) { Text("Удалить") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Отмена") } })
}

@Composable
private fun JourneyMenuItem(label: String, icon: Int, danger: Boolean = false, click: () -> Unit) {
    val colors = SoundScapeTheme.colors
    val tint = if (danger) colors.danger else colors.text
    DropdownMenuItem(text = { Text(label, color = tint) }, onClick = click,
        leadingIcon = { Icon(painterResource(icon), null, tint = tint) })
}

@Composable
private fun JourneyDetailMap(form: JourneyForm, apiKey: String) {
    val colors = SoundScapeTheme.colors
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = colors.surfaceAlt) {
        Column {
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_map), null, Modifier.size(20.dp), tint = colors.primary)
                Text("Карта маршрута", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                    color = colors.primary)
                Text(journeyEditorQuantity(form.stops.size, "остановка", "остановки", "остановок"),
                    style = MaterialTheme.typography.labelSmall, color = colors.textMuted)
            }
            JourneyMap(form.stops, apiKey, Modifier.fillMaxWidth().padding(horizontal = 8.dp)
                .height(288.dp).clip(MaterialTheme.shapes.small), detailPreview = true)
            Text(form.stops.joinToString(" → ") { it.title }.ifEmpty { "Пока нет остановок" },
                Modifier.align(Alignment.CenterHorizontally).padding(10.dp),
                style = MaterialTheme.typography.labelMedium, color = colors.primary,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun JourneyDetailInfo(form: JourneyForm) {
    val colors = SoundScapeTheme.colors
    val (label, icon) = when (form.visibility) {
        Visibility.PUBLIC -> "Публичное" to R.drawable.ic_globe
        Visibility.UNLISTED -> "По ссылке" to R.drawable.ic_external_link
        Visibility.PRIVATE -> "Только я" to R.drawable.ic_lock
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Моё путешествие · $label", Modifier.weight(1f, fill = false), color = colors.textMuted,
            style = MaterialTheme.typography.labelMedium)
        Icon(painterResource(icon), null, Modifier.size(18.dp), tint = colors.textMuted)
    }
    Text(form.title, style = MaterialTheme.typography.headlineSmall, color = colors.text)
    if (form.description.isNotBlank()) Text(form.description, color = colors.textMuted)
}

@Composable
private fun JourneyDetailDurations(form: JourneyForm) {
    val colors = SoundScapeTheme.colors
    val route = form.savedRoute ?: form.preview
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Вся музыка" to route.totalDuration, "В приложении" to route.inAppDuration)
            .forEachIndexed { index, (label, duration) ->
                Surface(Modifier.weight(1f).fillMaxHeight(),
                    shape = MaterialTheme.shapes.medium, color = colors.surface) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(label, style = MaterialTheme.typography.labelSmall, color = colors.textMuted)
                        Text(duration.clock(), style = MaterialTheme.typography.headlineSmall,
                            color = if (index == 0) colors.text else colors.primary)
                    }
                }
            }
    }
}

@Composable
private fun JourneyDetailPlayback(form: JourneyForm, actions: JourneyActions, busy: Boolean) {
    val index = form.tracks.indexOfFirst { it.availability == TrackAvailability.IN_APP }
    SoundScapeButton(if (index >= 0) "Слушать маршрут" else "Нет доступных композиций",
        { actions.play(index) }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !busy && index >= 0,
        leadingIcon = { Icon(painterResource(R.drawable.ic_play), null, Modifier.size(18.dp)) })
}

@Composable
private fun JourneyDetailStop(index: Int, stop: Waypoint) {
    val colors = SoundScapeTheme.colors
    val description = stop.description?.takeIf(String::isNotBlank)
    var expanded by remember { mutableStateOf(false) }
    Surface(shape = MaterialTheme.shapes.medium, color = colors.surface) {
        Column {
            Row(Modifier.fillMaxWidth()
                .clickable(enabled = description != null) { expanded = !expanded }.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text((index + 1).toString().padStart(2, '0'),
                    Modifier.background(colors.primarySoft, MaterialTheme.shapes.small).padding(8.dp),
                    color = colors.primary, style = MaterialTheme.typography.labelMedium)
                Text(stop.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                if (description != null) {
                    Icon(painterResource(R.drawable.ic_chevron_down), if (expanded) "Свернуть" else "Подробнее")
                }
            }
            if (expanded) description?.let {
                Text(it, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
            }
        }
    }
}

@Composable
private fun JourneyDetailTrack(
    index: Int, track: com.soundscape.app.core.domain.model.Track, playable: Boolean, enabled: Boolean,
    external: (() -> Unit)?,
) {
    val colors = SoundScapeTheme.colors
    Surface(shape = MaterialTheme.shapes.medium, color = colors.surface) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text((index + 1).toString().padStart(2, '0'), color = colors.textMuted,
                style = MaterialTheme.typography.labelSmall)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(track.title, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                Text(track.artist, color = colors.textMuted, style = MaterialTheme.typography.bodySmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!playable) {
                if (external != null) {
                    IconButton(external, enabled = enabled, modifier = Modifier.size(44.dp)) {
                        Icon(painterResource(R.drawable.ic_external_link), "Открыть внешний источник",
                            Modifier.size(18.dp), tint = colors.primary)
                    }
                } else {
                    Icon(painterResource(R.drawable.ic_external_link), "Внешний источник",
                        Modifier.padding(8.dp).size(18.dp), tint = colors.textMuted)
                }
            }
        }
    }
}
