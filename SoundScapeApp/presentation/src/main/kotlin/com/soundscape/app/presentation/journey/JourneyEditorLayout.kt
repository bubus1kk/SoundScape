package com.soundscape.app.presentation.journey

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTopBarShape
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.generation.JourneyDragState

@Composable
internal fun JourneyEditorContent(
    form: JourneyForm, busy: Boolean, notice: String?, apiKey: String, actions: JourneyActions,
) {
    val colors = SoundScapeTheme.colors
    val scroll = rememberScrollState()
    val stopsDrag = remember(scroll) { JourneyDragState(scroll) }
    val tracksDrag = remember(scroll) { JourneyDragState(scroll) }
    val initial = remember(form.id) { form.input() }
    var leaving by remember { mutableStateOf(false) }
    val back = { if (!busy) { if (form.input() != initial) leaving = true else actions.back() } }
    BackHandler { back() }
    Column(Modifier.fillMaxSize().background(colors.background).imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().background(colors.surface, SoundScapeTopBarShape),
            contentAlignment = Alignment.Center) {
            Row(Modifier.widthIn(max = 680.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(back, enabled = !busy) {
                    Icon(painterResource(R.drawable.ic_ss03_chevron_left), "Назад", tint = colors.text)
                }
                Text(if (form.revision == null) "Новое путешествие" else "Редактировать путешествие",
                    Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                    color = colors.text, textAlign = TextAlign.Center)
                Box(Modifier.size(48.dp))
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Column(Modifier.widthIn(max = 680.dp).weight(1f).fillMaxWidth()
            .onGloballyPositioned { viewport ->
                val top = viewport.positionInRoot().y
                stopsDrag.viewportTop = top
                tracksDrag.viewportTop = top
                stopsDrag.viewportHeight = viewport.size.height
                tracksDrag.viewportHeight = viewport.size.height
            }.verticalScroll(scroll).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Overview(form, true, busy, apiKey, actions)
            JourneyRows(form, false, true, busy, scroll, actions, stopsDrag)
            if (form.stops.map { it.stop } != initial.stops) {
                RouteChangedNotice()
            }
            JourneyEditorHeading("Музыка путешествия", "${form.tracks.size} тр.", badge = true)
            JourneyEditorDurations(form)
            if (form.playlistUnavailable) Text("Плейлист недоступен. Проверьте сеть и откройте его снова.",
                color = colors.textMuted)
            JourneyRows(form, true, true, busy, scroll, actions, tracksDrag)
            JourneyEditorOptions(form, busy, actions)
        }
        JourneySaveFooter(form, busy, notice, actions.save)
    }
    if (leaving) AlertDialog(onDismissRequest = { leaving = false }, title = { Text("Выйти без сохранения?") },
        text = { Text("Изменения не сохранены. Можно вернуться и сохранить черновик на устройстве.") },
        confirmButton = { TextButton({ leaving = false; actions.back() }) { Text("Выйти") } },
        dismissButton = { TextButton({ leaving = false }) { Text("Продолжить редактирование") } })
}

@Composable
private fun JourneySaveFooter(form: JourneyForm, busy: Boolean, notice: String?, save: () -> Unit) {
    val colors = SoundScapeTheme.colors
    Surface(color = colors.surface) {
        Column(Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            notice?.let {
                Text(it, Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodySmall, color = colors.text)
            }
            SoundScapeButton(if (form.revision == null) "Сохранить путешествие" else "Сохранить изменения",
                save, Modifier.fillMaxWidth(), enabled = !busy && form.valid, shape = RoundedCornerShape(14.dp))
        }
    }
}

@Composable
private fun RouteChangedNotice() {
    val colors = SoundScapeTheme.colors
    Surface(shape = RoundedCornerShape(14.dp), color = colors.primarySoft) {
        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(painterResource(R.drawable.ic_info), null, Modifier.size(20.dp), tint = colors.primary)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Маршрут изменён", style = MaterialTheme.typography.titleSmall, color = colors.text)
                Text("Проверь соответствие музыкальной подборки новому порядку мест перед сохранением.",
                    style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
            }
        }
    }
}

@Composable
internal fun JourneyEditorFields(form: JourneyForm, busy: Boolean, change: (JourneyForm) -> Unit) {
    val colors = SoundScapeTheme.colors
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = colors.surface, unfocusedContainerColor = colors.surface,
        disabledContainerColor = colors.surface, focusedBorderColor = colors.primary,
        unfocusedBorderColor = colors.outline, focusedTextColor = colors.text,
        unfocusedTextColor = colors.text, focusedPlaceholderColor = colors.textMuted,
        unfocusedPlaceholderColor = colors.textMuted)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Название путешествия *", style = MaterialTheme.typography.labelLarge, color = colors.text)
        OutlinedTextField(form.title, { change(form.copy(title = it)) }, Modifier.fillMaxWidth()
            .semantics { contentDescription = "Название путешествия *" },
            enabled = !busy, singleLine = true, isError = form.title.length > 150,
            placeholder = { Text("Например, Ночные огни Европы") }, shape = RoundedCornerShape(16.dp),
            colors = fieldColors)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Описание", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = colors.text)
            Text("Необязательно", style = MaterialTheme.typography.labelSmall, color = colors.textMuted)
        }
        OutlinedTextField(form.description, { change(form.copy(description = it)) }, Modifier.fillMaxWidth()
            .semantics { contentDescription = "Описание" },
            enabled = !busy, minLines = 3, isError = form.description.length > 2000,
            placeholder = { Text("Опиши идею своего музыкального маршрута…") },
            shape = RoundedCornerShape(16.dp), colors = fieldColors,
            supportingText = { Text("${form.description.length}/2000") })
    }
}

@Composable
internal fun JourneyEditorHeading(label: String, count: String, badge: Boolean = false) {
    val colors = SoundScapeTheme.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = colors.text)
        Text(count, if (badge) Modifier.background(colors.surfaceAlt, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 4.dp) else Modifier,
            style = MaterialTheme.typography.labelSmall, color = colors.textMuted)
    }
}

@Composable
private fun JourneyEditorDurations(form: JourneyForm) {
    val colors = SoundScapeTheme.colors
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf("Вся музыка" to form.preview.totalDuration, "В приложении" to form.preview.inAppDuration)
            .forEachIndexed { index, (label, duration) ->
                Surface(Modifier.weight(1f), shape = RoundedCornerShape(15.dp), color = colors.surface) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(label, style = MaterialTheme.typography.labelSmall, color = colors.textMuted)
                        Text(duration.clock(), style = MaterialTheme.typography.headlineSmall,
                            color = if (index == 0) colors.text else colors.primary)
                    }
                }
            }
    }
}

internal fun journeyEditorQuantity(count: Int, one: String, few: String, many: String): String {
    val label = when {
        count % 100 in 11..14 -> many
        count % 10 == 1 -> one
        count % 10 in 2..4 -> few
        else -> many
    }
    return "$count $label"
}

@Composable
internal fun JourneyEditorRow(
    modifier: Modifier, handle: Modifier, index: Int, title: String, track: Track?, stop: Waypoint?,
    busy: Boolean, remove: () -> Unit,
) {
    val colors = SoundScapeTheme.colors
    if (track != null) {
        Surface(modifier, shape = RoundedCornerShape(15.dp), color = colors.surface) {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text((index + 1).toString().padStart(2, '0'), style = MaterialTheme.typography.labelSmall,
                    color = colors.textMuted)
                Column(Modifier.weight(1f).padding(horizontal = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.labelLarge, color = colors.text,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.artist, style = MaterialTheme.typography.bodySmall, color = colors.textMuted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (track.availability == TrackAvailability.EXTERNAL_ONLY) {
                    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_external_link), "Внешний источник",
                            Modifier.size(18.dp),
                        tint = colors.textMuted)
                    }
                }
                Icon(painterResource(R.drawable.ic_grip_vertical), null,
                    handle.size(44.dp).padding(12.dp), tint = colors.primary)
                RemoveJourneyItem(title, busy, remove)
            }
        }
        return
    }
    var expanded by remember { mutableStateOf(false) }
    Surface(modifier, shape = RoundedCornerShape(15.dp), color = colors.surface) {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text((index + 1).toString().padStart(2, '0'),
                    Modifier.background(colors.primarySoft, RoundedCornerShape(10.dp)).padding(10.dp),
                    style = MaterialTheme.typography.labelMedium, color = colors.primary)
                TextButton(onClick = { expanded = !expanded },
                    enabled = !busy && stop != null, modifier = Modifier.weight(1f)) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(title, style = MaterialTheme.typography.titleSmall, color = colors.text)
                        if (stop?.stop?.kind?.name == "PIN") {
                            Text("Отметка", style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
                        }
                    }
                }
                Icon(painterResource(R.drawable.ic_grip_vertical), null,
                    handle.size(44.dp).padding(12.dp), tint = colors.primary)
                RemoveJourneyItem(title, busy, remove)
            }
            if (expanded) stop?.description?.let {
                Text(it, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
            }
        }
    }
}

@Composable
private fun RemoveJourneyItem(title: String, busy: Boolean, remove: () -> Unit) {
    IconButton(remove, enabled = !busy) {
        Icon(painterResource(R.drawable.ic_x), "Удалить $title", Modifier.size(18.dp),
            tint = SoundScapeTheme.colors.textMuted)
    }
}
