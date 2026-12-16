package com.soundscape.app.presentation.journey

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.JourneyRouteStatus
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.map.JourneyMap
import java.util.UUID
import kotlin.time.Duration

data class JourneyActions(
    val back: () -> Unit,
    val edit: () -> Unit,
    val change: (JourneyForm) -> Unit,
    val pick: (Boolean) -> Unit,
    val generate: () -> Unit,
    val save: () -> Unit,
    val local: () -> Unit,
    val delete: () -> Unit,
    val playlist: (UUID) -> Unit,
    val play: (Int) -> Unit,
    val shuffle: () -> Unit,
    val share: (() -> Unit)? = null,
)

@Composable
fun JourneyContent(
    form: JourneyForm, editing: Boolean, busy: Boolean, notice: String?, apiKey: String, actions: JourneyActions,
) {
    if (editing) {
        JourneyEditorContent(form, busy, notice, apiKey, actions)
        return
    }
    val scroll = key(editing) { rememberScrollState() }
    val colors = SoundScapeTheme.colors
    Column(Modifier.fillMaxSize().background(colors.background), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().background(colors.surface), verticalAlignment = Alignment.CenterVertically) {
            IconButton(actions.back, enabled = !busy) {
                Icon(painterResource(R.drawable.ic_ss03_chevron_left), "Назад")
            }
            Text("Музыкальное путешествие", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            JourneyMenu(actions, busy)

        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        notice?.let { Text(it, Modifier.padding(8.dp), color = colors.primary) }
        Column(Modifier.widthIn(max = 680.dp).weight(1f).fillMaxWidth().verticalScroll(scroll).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Overview(form, false, busy, apiKey, actions)
            JourneyRows(form, false, false, busy, scroll, actions)
            Heading("Музыка путешествия", form.tracks.size)
            if (form.playlistUnavailable) Text("Плейлист недоступен. Проверьте сеть и откройте его снова.")
            JourneyRows(form, true, false, busy, scroll, actions)
            form.playlist?.let { TextButton({ actions.playlist(it) }) { Text("Открыть плейлист") } }
            ConfirmDelete(actions, busy)
        }
    }
}

@Composable
private fun JourneyMenu(actions: JourneyActions, busy: Boolean) {
    actions.share?.let {
        IconButton(it, enabled = !busy) {
            Icon(painterResource(R.drawable.ic_share), "Поделиться", tint = SoundScapeTheme.colors.primary)
        }
    }
    TextButton(actions.edit, enabled = !busy) { Text("Изменить") }
}

@Composable
private fun ConfirmDelete(actions: JourneyActions, busy: Boolean) {
    var confirm by remember { mutableStateOf(false) }
    TextButton({ confirm = true }, enabled = !busy) {
        Text("Удалить путешествие", color = SoundScapeTheme.colors.danger)
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Удалить путешествие?") },
        text = { Text("Связанный плейлист останется в медиатеке.") },
        confirmButton = { TextButton({ confirm = false; actions.delete() }) { Text("Удалить") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Отмена") } })
}

@Composable
private fun Listen(form: JourneyForm, actions: JourneyActions) {
    val index = form.tracks.indexOfFirst { it.availability == TrackAvailability.IN_APP }
    Row(verticalAlignment = Alignment.CenterVertically) {
        SoundScapeButton(if (index >= 0) "Слушать маршрут" else "Нет доступных композиций",
            { actions.play(index) }, Modifier.weight(1f), enabled = index >= 0)
        IconButton(actions.shuffle, enabled = index >= 0) {
            Icon(painterResource(R.drawable.ic_ss03_shuffle), "Перемешать")
        }
    }
}

private const val SECONDS_PER_MINUTE = 60

internal fun Duration.clock() =
    "${inWholeMinutes}:${(inWholeSeconds % SECONDS_PER_MINUTE).toString().padStart(2, '0')}"

@Composable
private fun Durations(form: JourneyForm, editing: Boolean) {
    val route = if (editing) form.preview else form.savedRoute ?: form.preview
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Вся музыка" to route.totalDuration, "В приложении" to route.inAppDuration).forEachIndexed { i, pair ->
            Surface(Modifier.weight(1f), shape = MaterialTheme.shapes.medium, color = SoundScapeTheme.colors.surface) {
                Column(Modifier.padding(12.dp)) {
                    Text(pair.first, style = MaterialTheme.typography.labelMedium)
                    Text(pair.second.clock(), style = MaterialTheme.typography.headlineSmall,
                        color = if (i == 0) SoundScapeTheme.colors.text else SoundScapeTheme.colors.primary)
                }
            }
        }
    }
}

@Composable
private fun Heading(label: String, count: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Text(count.toString(), color = SoundScapeTheme.colors.primary)
    }
}

@Composable
internal fun Overview(form: JourneyForm, editing: Boolean, busy: Boolean, apiKey: String, actions: JourneyActions) {
    if (editing) JourneyEditorFields(form, busy, actions.change) else {
        JourneyMap(form.stops, apiKey, Modifier.fillMaxWidth().height(192.dp).clip(MaterialTheme.shapes.medium))
        Text(form.title, style = MaterialTheme.typography.headlineSmall)
        if (form.description.isNotBlank()) Text(form.description)
        Durations(form, false)
        Listen(form, actions)
    }
    if (form.savedRoute?.status == JourneyRouteStatus.NEEDS_EDIT && !editing ||
        form.stops.any { it.point == null }) Text("Некоторые остановки недоступны. Измените маршрут.")
    if (editing) JourneyEditorHeading("Маршрут", journeyEditorQuantity(form.stops.size,
        "остановка", "остановки", "остановок"))
    else Heading("Остановки маршрута", form.stops.size)
    if (editing) {
        Text(form.stops.mapIndexed { i, stop -> "${i + 1}. ${stop.title}" }.joinToString(" → ")
            .ifEmpty { "Добавьте минимум два места" },
            Modifier.fillMaxWidth().background(SoundScapeTheme.colors.primarySoft,
                MaterialTheme.shapes.medium).padding(14.dp))
        if (form.stops.size >= 2 && form.stops.all { it.point != null }) {
            JourneyMap(form.stops, apiKey, Modifier.fillMaxWidth().height(240.dp).clip(MaterialTheme.shapes.medium),
                editorPreview = true)
        }
    }
}
