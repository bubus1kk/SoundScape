package com.soundscape.app.presentation.journey

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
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
    val openExternal: ((UUID) -> Unit)? = null,
)

@Composable
fun JourneyContent(
    form: JourneyForm, editing: Boolean, busy: Boolean, notice: String?, apiKey: String, actions: JourneyActions,
) {
    if (editing) {
        JourneyEditorContent(form, busy, notice, apiKey, actions)
        return
    }
    JourneyDetailContent(form, busy, notice, apiKey, actions)
}

private const val SECONDS_PER_MINUTE = 60

internal fun Duration.clock() =
    "${inWholeMinutes}:${(inWholeSeconds % SECONDS_PER_MINUTE).toString().padStart(2, '0')}"

@Composable
internal fun Overview(form: JourneyForm, editing: Boolean, busy: Boolean, apiKey: String, actions: JourneyActions) {
    if (editing) JourneyEditorFields(form, busy, actions.change)
    if (form.stops.any { it.point == null }) Text("Некоторые остановки недоступны. Измените маршрут.")
    if (editing) JourneyEditorHeading("Маршрут", journeyEditorQuantity(form.stops.size,
        "остановка", "остановки", "остановок"))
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
