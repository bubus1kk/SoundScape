package com.soundscape.app.presentation.map

import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.MapPlace
import com.soundscape.app.presentation.R
import java.util.UUID
import kotlinx.coroutines.delay

@Composable
internal fun MapNativeViewport(
    apiKey: String, model: MapViewModel, modifier: Modifier, offline: Boolean, layer: MapLayer,
    zoom: MapZoomControls, markers: List<MapPlace>, focus: MapPlace?, select: (UUID?) -> Unit,
    overlays: @Composable BoxScope.(BaseMapStatus, Boolean, () -> Unit) -> Unit,
) {
    var mapState by rememberSaveable { mutableStateOf<Bundle?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val colors = SoundScapeTheme.colors
    val markerColor = (if (layer == MapLayer.Own) colors.success else colors.primary).toArgb()
    var status by remember(attempt, markerColor, colors.surfaceAlt, apiKey) { mutableStateOf(BaseMapStatus.Loading) }
    val tilesMissing = offline && (status == BaseMapStatus.Failed || apiKey.isEmpty())
    LaunchedEffect(status, offline) {
        if (status == BaseMapStatus.Loading) {
            delay(if (offline) OFFLINE_TILE_GRACE_MS else ONLINE_TILE_GRACE_MS)
            status = BaseMapStatus.Failed
            shakeDebug { "base map load timed out (offline=$offline)" }
        }
    }
    Box(modifier.background(colors.surfaceAlt), contentAlignment = Alignment.Center) {
        key(attempt, markerColor, colors.surfaceAlt) {
            MapLibreMapView(
                apiKey = apiKey,
                initialState = mapState,
                callbacks = NativeMapCallbacks(
                    saveState = { mapState = it },
                    baseLoaded = { status = BaseMapStatus.Ready },
                    baseFailed = { status = BaseMapStatus.Failed },
                    cameraMoving = model::onCameraMove,
                    viewportReady = model::onCameraIdle,
                    select = select,
                ),
                places = markers.map { it.marker() },
                selected = focus?.marker(),
                markerColor = markerColor,
                zoom = zoom,
                modifier = Modifier.fillMaxSize().testTag("ss09-map").mapZoomActions(zoom),
            )
        }
        if (status != BaseMapStatus.Ready) {
            Box(Modifier.matchParentSize().background(colors.surfaceAlt))
        }
        if (tilesMissing) OfflineMapPlaceholder()
        overlays(status, tilesMissing) { attempt++ }
        if (apiKey.isNotEmpty() && !tilesMissing) MapAttribution()
    }
}

@Composable
private fun Modifier.mapZoomActions(zoom: MapZoomControls): Modifier {
    val zoomIn = stringResource(R.string.map_zoom_increase)
    val zoomOut = stringResource(R.string.map_zoom_decrease)
    val canZoomIn = zoom.canZoomIn
    val canZoomOut = zoom.canZoomOut
    return semantics {
        customActions = buildList {
            if (canZoomIn) add(CustomAccessibilityAction(zoomIn) { zoom.changeBy(1.0); true })
            if (canZoomOut) add(CustomAccessibilityAction(zoomOut) { zoom.changeBy(-1.0); true })
        }
    }
}

private const val OFFLINE_TILE_GRACE_MS = 4_000L
private const val ONLINE_TILE_GRACE_MS = 15_000L
