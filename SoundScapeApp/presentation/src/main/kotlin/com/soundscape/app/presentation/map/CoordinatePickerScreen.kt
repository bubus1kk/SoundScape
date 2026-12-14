package com.soundscape.app.presentation.map

import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.presentation.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun CoordinatePickerScreen(
    apiKey: String,
    initialPoint: GeoPoint?,
    locate: suspend () -> CoordinatePickerLocation,
    onCancel: () -> Unit,
    onConfirm: (GeoPoint) -> Unit,
    offline: Boolean = false,
) {
    val zoom = remember { MapZoomControls() }
    val scope = rememberCoroutineScope()
    val gps = remember { CoordinatePickerGps() }
    var point by remember { mutableStateOf<GeoPoint?>(null) }
    var lastCenter by rememberSaveable { mutableStateOf<DoubleArray?>(null) }
    var moving by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf(BaseMapStatus.Loading) }
    var cameraState by rememberSaveable { mutableStateOf<Bundle?>(null) }
    val settings = gps.result as? CoordinatePickerLocation.SettingsRequired
    BackHandler(enabled = settings != null) { gps.clear() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { gps.job?.cancel() }
    Column(Modifier.fillMaxSize().background(SoundScapeTheme.colors.surface).navigationBarsPadding()) {
        CoordinatePickerHeader(if (settings == null) onCancel else gps::clear)
        CoordinatePickerLayout(showSelection = status == BaseMapStatus.Ready && settings == null, map = {
            CoordinatePickerMap(
                apiKey, initialPoint, zoom, cameraState, saveCamera = { cameraState = it },
                onStatus = { status = it },
                onMoving = { moving = true },
                onPoint = { center ->
                    point = restoredPickerCenter(center, lastCenter)
                    lastCenter = point?.let { doubleArrayOf(it.latitude, it.longitude) }
                    moving = false
                },
                onGesture = gps::cancel,
            )
            if (status == BaseMapStatus.Ready) {
                if (settings == null) CoordinatePickerMapControls(zoom, gps, offline) {
                    gps.job = scope.launch { gps.locate(locate, zoom) }
                } else CoordinatePickerSettings(open = { gps.clear(); settings.open() }, manual = gps::clear)
            }
        }) {
            CoordinatePickerSelection(point, !moving, onConfirm)
        }
    }
}

@Composable
private fun CoordinatePickerLayout(
    showSelection: Boolean, map: @Composable () -> Unit, selection: @Composable () -> Unit,
) {
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    if (landscape) {
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxHeight()) { map() }
            if (showSelection) {
                Column(
                    Modifier.widthIn(max = 300.dp).fillMaxHeight().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center,
                ) { selection() }
            }
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) { map() }
            if (showSelection) selection()
        }
    }
}

private class CoordinatePickerGps {
    var job: Job? = null
    var loading by mutableStateOf(false)
        private set
    var result by mutableStateOf<CoordinatePickerLocation?>(null)
        private set

    suspend fun locate(find: suspend () -> CoordinatePickerLocation, zoom: MapZoomControls) {
        result = null
        loading = true
        try {
            val fix = find()
            if (fix is CoordinatePickerLocation.Fixed) zoom.centerOn(fix.point)
            result = fix
        } finally {
            loading = false
        }
    }

    fun clear() { result = null }

    fun cancel() {
        job?.cancel()
        clear()
    }
}

@Composable
private fun CoordinatePickerMap(
    apiKey: String, initial: GeoPoint?, zoom: MapZoomControls, cameraState: Bundle?,
    saveCamera: (Bundle) -> Unit, onStatus: (BaseMapStatus) -> Unit,
    onMoving: () -> Unit, onPoint: (GeoPoint?) -> Unit, onGesture: () -> Unit,
) {
    var attempt by remember { mutableIntStateOf(0) }
    var status by remember(attempt) { mutableStateOf(BaseMapStatus.Loading) }
    val colors = SoundScapeTheme.colors
    LaunchedEffect(attempt) {
        delay(MAP_LOAD_TIMEOUT_MS)
        if (status == BaseMapStatus.Loading) status = BaseMapStatus.Failed
    }
    LaunchedEffect(status) { onStatus(status) }
    key(attempt) {
        MapLibreMapView(
            apiKey, cameraState,
            NativeMapCallbacks(
                saveState = saveCamera,
                baseLoaded = { status = if (apiKey.isBlank()) BaseMapStatus.Failed else BaseMapStatus.Ready },
                baseFailed = { if (status != BaseMapStatus.Ready) status = BaseMapStatus.Failed },
                cameraMoving = onMoving,
                viewportReady = {},
                select = {},
                pickerCenter = onPoint,
                pickerGesture = onGesture,
            ),
            places = emptyList(),
            selected = null,
            markerColor = colors.primary.toArgb(),
            zoom = zoom,
            modifier = Modifier.fillMaxSize().testTag("ss11-map"),
            pickerStart = initial,
        )
    }
    if (status != BaseMapStatus.Ready) CoordinatePickerMapStatus(status) { attempt++ }
}

private const val MAP_LOAD_TIMEOUT_MS = 15_000L

@Composable
private fun CoordinatePickerMapControls(
    zoom: MapZoomControls, gps: CoordinatePickerGps, offline: Boolean, onLocate: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Icon(
            painterResource(R.drawable.ic_map_pin_filled), null,
            Modifier.align(Alignment.Center).offset(y = (-19).dp).size(40.dp),
            tint = SoundScapeTheme.colors.primary,
        )
        MapAttribution()
        CoordinatePickerTools(
            zoom, !gps.loading, Modifier.align(Alignment.TopEnd).padding(12.dp), gps::cancel, onLocate,
        )
        val message = pickerNotice(gps, offline)
        if (message != null) {
            Surface(
                Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 12.dp, end = 68.dp),
                color = SoundScapeTheme.colors.surface, shape = MaterialTheme.shapes.small,
            ) {
                Text(stringResource(message), Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun pickerNotice(gps: CoordinatePickerGps, offline: Boolean): Int? = when {
    gps.loading -> R.string.coordinate_picker_location_loading
    gps.result is CoordinatePickerLocation.Fixed -> R.string.coordinate_picker_location_found
    gps.result == CoordinatePickerLocation.Denied -> R.string.coordinate_picker_location_denied
    gps.result == CoordinatePickerLocation.Unavailable -> R.string.coordinate_picker_location_unavailable
    offline -> R.string.coordinate_picker_offline
    else -> null
}

@Composable
private fun CoordinatePickerSettings(open: () -> Unit, manual: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(SoundScapeTheme.colors.surfaceAlt)
            .pointerInput(Unit) { detectTapGestures { } }.padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(color = SoundScapeTheme.colors.surface, shape = MaterialTheme.shapes.medium) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(painterResource(R.drawable.ic_settings), null, tint = SoundScapeTheme.colors.primary)
                Text(stringResource(R.string.coordinate_picker_location_settings),
                    style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.coordinate_picker_location_settings_detail), textAlign = TextAlign.Center)
                SoundScapeButton(
                    stringResource(R.string.coordinate_picker_open_settings), open, Modifier.fillMaxWidth(),
                )
                TextButton(onClick = manual) { Text(stringResource(R.string.coordinate_picker_manual)) }
            }
        }
    }
}

@Composable
private fun CoordinatePickerHeader(onCancel: () -> Unit) {
    val colors = SoundScapeTheme.colors
    Box(Modifier.fillMaxWidth().height(56.dp), contentAlignment = Alignment.Center) {
        IconButton(onCancel, Modifier.align(Alignment.CenterStart).padding(start = 12.dp)) {
            Icon(painterResource(R.drawable.ic_ss03_chevron_left), stringResource(R.string.profile_back),
                tint = colors.text)
        }
        Text(stringResource(R.string.coordinate_picker_title), style = MaterialTheme.typography.titleMedium,
            color = colors.text)
        Text(stringResource(R.string.coordinate_picker_step), Modifier.align(Alignment.CenterEnd).padding(end = 16.dp),
            style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
    }
}

@Composable
private fun CoordinatePickerTools(
    zoom: MapZoomControls, canLocate: Boolean, modifier: Modifier, onManual: () -> Unit, locate: () -> Unit,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MapTool(R.drawable.ic_plus, R.string.map_zoom_increase, zoom.canZoomIn) {
            onManual()
            zoom.changeBy(1.0)
        }
        MapTool(R.drawable.ic_minus, R.string.map_zoom_decrease, zoom.canZoomOut) {
            onManual()
            zoom.changeBy(-1.0)
        }
        MapTool(R.drawable.ic_locate_fixed, R.string.coordinate_picker_locate, canLocate, action = locate)
    }
}

@Composable
private fun CoordinatePickerMapStatus(status: BaseMapStatus, retry: () -> Unit) {
    val colors = SoundScapeTheme.colors
    val loading = status == BaseMapStatus.Loading
    Box(Modifier.fillMaxSize().background(colors.surfaceAlt).padding(24.dp), contentAlignment = Alignment.Center) {
        Surface(color = colors.surface, shape = MaterialTheme.shapes.medium) {
            Column(
                Modifier.fillMaxWidth().padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (loading) CircularProgressIndicator(Modifier.size(24.dp))
                else Icon(painterResource(R.drawable.ic_map_pin_off), null, tint = colors.primary)
                val title = if (loading) R.string.coordinate_picker_loading else R.string.coordinate_picker_failed
                Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(if (loading) R.string.coordinate_picker_loading_detail
                        else R.string.coordinate_picker_failed_detail),
                    style = MaterialTheme.typography.bodySmall, color = colors.textMuted, textAlign = TextAlign.Center,
                )
                if (!loading) SoundScapeButton(stringResource(R.string.map_retry), retry, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun CoordinatePickerSelection(
    point: GeoPoint?, ready: Boolean, confirm: (GeoPoint) -> Unit,
) {
    val colors = SoundScapeTheme.colors
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.align(Alignment.CenterHorizontally).size(36.dp, 4.dp).background(colors.outline, CircleShape))
        Text(stringResource(R.string.coordinate_picker_selection), style = MaterialTheme.typography.titleMedium,
            color = colors.text)
        Surface(color = colors.surfaceAlt, shape = MaterialTheme.shapes.small) {
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CoordinatePickerValue(
                    R.string.coordinate_picker_latitude, point?.latitude, 'N', 'S', Modifier.weight(1f),
                )
                CoordinatePickerValue(
                    R.string.coordinate_picker_longitude, point?.longitude, 'E', 'W', Modifier.weight(1f),
                )
            }
        }
        SoundScapeButton(
            stringResource(R.string.coordinate_picker_continue), { point?.let(confirm) }, Modifier.fillMaxWidth(),
            enabled = ready && point != null, shape = MaterialTheme.shapes.small,
        )
    }
}

@Composable
private fun CoordinatePickerValue(
    label: Int, value: Double?, positive: Char, negative: Char, modifier: Modifier,
) {
    val colors = SoundScapeTheme.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.labelSmall, color = colors.textMuted)
        val formatted = value?.let {
            stringResource(R.string.coordinate_picker_degrees, kotlin.math.abs(it), if (it < 0) negative else positive)
        } ?: stringResource(R.string.coordinate_picker_empty)
        Text(formatted, style = MaterialTheme.typography.labelLarge, color = colors.text)
    }
}
