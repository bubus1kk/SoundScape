package com.soundscape.app.presentation.journey

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButtonVariant
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.presentation.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun JourneyEditorOptions(form: JourneyForm, busy: Boolean, actions: JourneyActions) {
    val colors = SoundScapeTheme.colors
    var visibilityOpen by remember { mutableStateOf(false) }
    val canGenerate = !busy && form.preview.canGenerate && form.stops.all { it.isPublic } && !form.playlistUnavailable
    EditorOptionCard(R.drawable.ic_sparkles, "Сгенерировать по маршруту",
        "ИИ подберёт музыку с учётом остановок", canGenerate, true, actions.generate)
    if (!form.preview.canGenerate) Text("Для генерации нужны минимум два публичных места.",
        style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
    Text("Видимость", style = MaterialTheme.typography.titleMedium, color = colors.text)
    EditorOptionCard(visibilityIcon(form.visibility), visibilityTitle(form.visibility),
        visibilityDescription(form.visibility), !busy, false, { visibilityOpen = true })
    if (form.tracks.map { it.id } != form.original && form.tracks.isNotEmpty()) {
        Text(when (form.visibility) {
            Visibility.PUBLIC -> "Новый плейлист тоже будет публичным."
            Visibility.PRIVATE -> "Новый плейлист будет доступен только тебе."
            Visibility.UNLISTED -> "Для новой подборки выберите «Только я» или «Публично»."
        }, style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
    }
    if (form.visibility != Visibility.PRIVATE && form.stops.any { !it.isPublic })
        Text("Есть закрытые остановки.", style = MaterialTheme.typography.bodySmall, color = colors.danger)
    SoundScapeButton("Сохранить черновик на устройстве", actions.local, Modifier.fillMaxWidth(),
        SoundScapeButtonVariant.Outlined, enabled = !busy, shape = RoundedCornerShape(14.dp),
        outlineColor = colors.outline)
    if (visibilityOpen) ModalBottomSheet(
        onDismissRequest = { visibilityOpen = false }, containerColor = colors.surface,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Видимость путешествия", style = MaterialTheme.typography.titleLarge, color = colors.text)
            Visibility.entries.forEach { option ->
                EditorOptionCard(visibilityIcon(option), visibilityTitle(option), visibilityDescription(option),
                    !busy, form.visibility == option) {
                    actions.change(form.copy(visibility = option))
                    visibilityOpen = false
                }
            }
        }
    }
}

@Composable
private fun EditorOptionCard(icon: Int, title: String, description: String, enabled: Boolean,
    accent: Boolean, click: () -> Unit,
) {
    val colors = SoundScapeTheme.colors
    Surface(onClick = click, enabled = enabled, modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(15.dp), color = if (accent) colors.primarySoft else colors.surface) {
        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), null, Modifier.size(24.dp), tint = colors.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall,
                    color = if (enabled) colors.text else colors.textMuted)
                Text(description, style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
            }
            Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(20.dp), tint = colors.primary)
        }
    }
}

private fun visibilityTitle(value: Visibility) = when (value) {
    Visibility.PUBLIC -> "Публичное"
    Visibility.UNLISTED -> "По ссылке"
    Visibility.PRIVATE -> "Только я"
}

private fun visibilityDescription(value: Visibility) = when (value) {
    Visibility.PUBLIC -> "Путешествие доступно всем"
    Visibility.UNLISTED -> "Доступно тем, у кого есть ссылка"
    Visibility.PRIVATE -> "Путешествие доступно только тебе"
}

private fun visibilityIcon(value: Visibility) = when (value) {
    Visibility.PUBLIC -> R.drawable.ic_globe
    Visibility.UNLISTED -> R.drawable.ic_external_link
    Visibility.PRIVATE -> R.drawable.ic_lock
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JourneyGenerationSheet(form: JourneyForm, dismiss: () -> Unit, proceed: () -> Unit) {
    val colors = SoundScapeTheme.colors
    ModalBottomSheet(onDismissRequest = dismiss, containerColor = colors.surface) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Генерация по маршруту", style = MaterialTheme.typography.titleLarge, color = colors.text)
            Text("Используется маршрутный режим SS14.", style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted)
            Surface(shape = RoundedCornerShape(14.dp), color = colors.surfaceAlt) {
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(painterResource(R.drawable.ic_route), null, Modifier.size(24.dp), tint = colors.primary)
                    Text(form.stops.joinToString(" → ") { it.title }, color = colors.text,
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
            Text("Текущий плейлист не заменяется автоматически. В генераторе выбери маршрутный режим и остановки. " +
                "Подтверждённую подборку можно сохранить в медиатеку. " +
                "Возврат результата в путешествие пока не подключён.",
                style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
            SoundScapeButton("Перейти к генератору", proceed, Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp))
            SoundScapeButton("Отмена", dismiss, Modifier.fillMaxWidth(), SoundScapeButtonVariant.Outlined,
                shape = RoundedCornerShape(14.dp), outlineColor = colors.outline)
        }
    }
}
