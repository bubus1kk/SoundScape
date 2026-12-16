package com.soundscape.app.presentation.diary

import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.presentation.map.MapMarker
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.map.MapLibreMapView
import com.soundscape.app.presentation.map.MapZoomControls
import com.soundscape.app.presentation.map.NativeMapCallbacks
import kotlinx.coroutines.delay

@Composable
internal fun DiaryMap(
    records: List<DiaryRecord>, apiKey: String, offline: Boolean,
    navigate: (DiaryDestination) -> Unit, modifier: Modifier, timeline: () -> Unit,
) {
    val markers = records.mapNotNull { record ->
        record.point?.let { MapMarker(record.id, it) }
    }
    when {
        markers.isEmpty() -> DiaryMessage(R.drawable.ic_map, R.string.diary_no_points,
            R.string.diary_no_points_hint, modifier, R.string.diary_return_timeline, action = timeline)
        apiKey.isBlank() -> DiaryMapUnavailable(offline, modifier, timeline)
        else -> DiaryMapContent(records, markers, apiKey, offline, navigate, modifier, timeline)
    }
}

@Composable
private fun DiaryMapContent(
    records: List<DiaryRecord>, markers: List<MapMarker>, apiKey: String, offline: Boolean,
    navigate: (DiaryDestination) -> Unit, modifier: Modifier, timeline: () -> Unit,
) {
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var camera by rememberSaveable { mutableStateOf<Bundle?>(null) }
    var attempt by remember { mutableStateOf(0) }
    var ready by remember(apiKey, offline, attempt) { mutableStateOf(false) }
    var failed by remember(apiKey, offline, attempt) { mutableStateOf(false) }
    val zoom = remember { MapZoomControls() }
    val selected = markers.firstOrNull { it.id.toString() == selectedId }
    val record = records.firstOrNull { it.id == selected?.id }
    val restoreCamera = remember(apiKey, offline, attempt) { camera }
    var framed by remember(apiKey, offline, attempt) { mutableStateOf(markers.takeIf { restoreCamera != null }) }
    LaunchedEffect(ready, markers) {
        if (ready && markers != framed) {
            zoom.framePoints(markers.map(MapMarker::coordinates))
            framed = markers
        }
        if (selected == null) selectedId = null
    }
    if (!ready && !failed) LaunchedEffect(apiKey, offline, attempt) {
        delay(MAP_LOAD_TIMEOUT_MS)
        failed = true
    }
    if (failed) {
        DiaryMapUnavailable(offline, modifier, timeline) { attempt++ }
        return
    }
    Box(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp))) {
        key(apiKey, offline, attempt) {
            MapLibreMapView(
                apiKey = apiKey,
                initialState = restoreCamera,
                callbacks = NativeMapCallbacks(
                    saveState = { camera = it },
                    baseLoaded = { ready = true },
                    baseFailed = { failed = true },
                    cameraMoving = {},
                    viewportReady = {},
                    select = { selectedId = it?.toString() },
                ),
                places = markers, selected = selected, markerColor = SoundScapeTheme.colors.primary.toArgb(),
                zoom = zoom, modifier = Modifier.fillMaxSize(),
            )
        }
        if (!ready) CircularProgressIndicator(Modifier.align(Alignment.Center))
        if (ready && offline) {
            Surface(Modifier.align(Alignment.TopStart).padding(8.dp), color = SoundScapeTheme.colors.surface) {
                Text(stringResource(R.string.diary_cached_map), Modifier.padding(4.dp),
                    style = MaterialTheme.typography.labelSmall)
            }
        }
        if (ready) {
            Surface(Modifier.align(Alignment.BottomStart).padding(8.dp), color = SoundScapeTheme.colors.surface) {
                Text(stringResource(R.string.diary_attribution), Modifier.padding(4.dp),
                    style = MaterialTheme.typography.labelSmall)
            }
        }
        if (record != null && ready) DiaryMapSelection(record, navigate, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun DiaryMapSelection(record: DiaryRecord, navigate: (DiaryDestination) -> Unit, modifier: Modifier) {
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        color = SoundScapeTheme.colors.surface) {
        Column(Modifier.padding(horizontal = 15.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(36.dp, 4.dp)
                .background(SoundScapeTheme.colors.outline, MaterialTheme.shapes.small))
            Text(record.title.ifBlank { stringResource(R.string.diary_untitled) },
                style = MaterialTheme.typography.titleMedium, maxLines = 3)
            Text(listOfNotNull(record.date?.format(diaryDate), record.location).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = SoundScapeTheme.colors.textMuted)
            Row(verticalAlignment = Alignment.CenterVertically) { DiaryVisibility(record.visibility) }
            val label = if (record.saved) R.string.diary_open
            else R.string.diary_resume
            SoundScapeButton(stringResource(label), { navigate(record.destination) }, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun DiaryMapUnavailable(
    offline: Boolean, modifier: Modifier, timeline: () -> Unit, retry: (() -> Unit)? = null,
) {
    DiaryMessage(
        if (offline) R.drawable.ic_offline else R.drawable.ic_map_pin_off,
        if (offline) R.string.diary_map_offline else R.string.diary_map_error,
        R.string.diary_map_error_hint, modifier,
        if (!offline && retry != null) R.string.diary_retry else R.string.diary_return_timeline,
        action = if (!offline && retry != null) retry else timeline,
    )
}

private const val MAP_LOAD_TIMEOUT_MS = 15_000L
