package com.soundscape.app.presentation.journey

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButtonVariant
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.generation.JourneyAutoScroll
import com.soundscape.app.presentation.generation.JourneyDragState
import com.soundscape.app.presentation.generation.orderedRowMotion
import com.soundscape.app.presentation.generation.reorderHandle
import com.soundscape.app.presentation.generation.reordered
import java.util.UUID

@Composable
internal fun JourneyRows(
    form: JourneyForm, music: Boolean, editing: Boolean, busy: Boolean, scroll: ScrollState, actions: JourneyActions,
    editorDrag: JourneyDragState? = null,
) {
    val drag = editorDrag ?: remember(scroll) { JourneyDragState(scroll) }
    DisposableEffect(drag) { onDispose(drag::reset) }
    JourneyAutoScroll(drag)
    val ids = if (music) form.tracks.map { it.id } else form.stops.map { it.stop.id }
    val order = remember(ids) { occurrenceKeys(ids) }
    val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
    val move: (UUID, Int) -> Unit = { id, to ->
        val from = order.indexOf(id)
        actions.change(if (music) form.copy(tracks = form.tracks.reordered(from, to))
            else form.copy(stops = form.stops.reordered(from, to)))
    }
    val viewportModifier = if (editorDrag != null) Modifier else Modifier.onGloballyPositioned {
        drag.viewportTop = it.positionInWindow().y + scroll.value
        drag.viewportHeight = scroll.viewportSize
    }
    Column(viewportModifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        order.forEachIndexed { index, id -> key(id) {
            val track = form.tracks.getOrNull(index).takeIf { music }
            val stop = form.stops.getOrNull(index).takeUnless { music }
            val title = track?.title ?: stop?.title.orEmpty()
            val handle = reorderHandle(drag, order, index, title, gap, !busy && ids.size > 1, move, false)
            JourneyRow(orderedRowMotion(drag, order, index), handle, index, title, track, stop, editing, busy,
                { actions.play(index) }) {
                actions.change(if (music) form.copy(tracks = form.tracks.filterIndexed { i, _ -> i != index })
                    else form.copy(stops = form.stops.filterIndexed { i, _ -> i != index }))
            }
        } }
    }
    if (editing) SoundScapeButton(if (music) "Добавить из каталога" else "Добавить место",
        { actions.pick(music) }, Modifier.fillMaxWidth(), SoundScapeButtonVariant.Outlined,
        enabled = !busy && form.canAdd(music))
}

@Composable
private fun JourneyRow(
    modifier: Modifier, handle: Modifier, index: Int, title: String,
    track: com.soundscape.app.core.domain.model.Track?, stop: Waypoint?, editing: Boolean, busy: Boolean,
    play: () -> Unit, remove: () -> Unit,
) {
    if (editing) {
        JourneyEditorRow(modifier, handle, index, title, track, stop, busy, remove)
        return
    }
    var expanded by remember { mutableStateOf(false) }
    val playable = track?.availability == TrackAvailability.IN_APP
    Surface(modifier, shape = MaterialTheme.shapes.medium,
        color = SoundScapeTheme.colors.surface) {
        Row(Modifier.fillMaxWidth().clickable(enabled = !busy && (playable || stop != null)) {
            if (playable) play() else expanded = !expanded
        }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text((index + 1).toString().padStart(2, '0'), Modifier.padding(end = 10.dp),
                color = SoundScapeTheme.colors.primary)
            Column(Modifier.weight(1f)) {
                RowDescription(title, track, stop, expanded, playable)
            }
            if (track != null) Text(track.duration.clock())
            if (editing) {
                Icon(painterResource(R.drawable.ic_grip_vertical), null,
                    handle
                        .size(44.dp).padding(12.dp))
                IconButton(remove, enabled = !busy) {
                    Icon(painterResource(R.drawable.ic_x), "Удалить $title")
                }
            } else if (playable || stop != null) {
                Icon(painterResource(if (track != null) R.drawable.ic_play else R.drawable.ic_chevron_down),
                    if (track != null) "Слушать" else "Подробнее", Modifier.padding(start = 8.dp).size(20.dp))
            }
        }
    }
}

private fun occurrenceKeys(ids: List<UUID>): List<UUID> {
    val seen = mutableSetOf<UUID>()
    return ids.map { if (seen.add(it)) it else UUID.randomUUID() }
}

private const val TRACK_LIMIT = 100
private const val STOP_LIMIT = 50

private fun JourneyForm.canAdd(music: Boolean) =
    if (music) !playlistUnavailable && tracks.size < TRACK_LIMIT else stops.size < STOP_LIMIT

@Composable
private fun RowDescription(
    title: String, track: com.soundscape.app.core.domain.model.Track?, stop: Waypoint?,
    expanded: Boolean, playable: Boolean,
) {
    Text(title, style = MaterialTheme.typography.titleSmall)
    val kind = if (stop?.stop?.kind?.name == "PIN") "Отметка" else "Место"
    Text(track?.artist ?: kind, style = MaterialTheme.typography.bodySmall)
    if (expanded) stop?.description?.let { Text(it) }
    if (track != null && !playable) {
        Text("Вне приложения", style = MaterialTheme.typography.labelSmall)
    }
}
