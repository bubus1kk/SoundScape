package com.soundscape.app.presentation.map

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.asinh
import kotlin.math.tan
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.presentation.journey.Waypoint
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineDasharray
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

private const val ROUTE_WIDTH = 3f
private const val EDITOR_ROUTE_OUTLINE_WIDTH = 6f
private const val EDITOR_STOP_RADIUS = 6f

internal fun Style.addJourneyLine(points: List<GeoPoint>, color: Int) {
    if (points.size < 2) return
    val line = LineString.fromLngLats(points.map { Point.fromLngLat(it.longitude, it.latitude) })
    addSource(GeoJsonSource("journey", line))
    addLayer(LineLayer("journey-path", "journey").withProperties(
        lineColor(color), lineWidth(ROUTE_WIDTH), lineDasharray(arrayOf(ROUTE_WIDTH, 2f))))
}

@Composable
internal fun JourneyMap(stops: List<Waypoint>, apiKey: String, modifier: Modifier, editorPreview: Boolean = false) {
    val pins = stops.mapNotNull { item -> item.point?.let { MapMarker(item.stop.id, it) } }
    key(pins, apiKey, editorPreview) {
        var failed by remember { mutableStateOf(false) }
        val incomplete = pins.size != stops.size || pins.isEmpty()
        if (incomplete) {
            Text(stops.mapIndexed { i, stop -> "${i + 1}. ${stop.title}" }.joinToString(" → "))
        } else Box(modifier) {
            val zoom = remember { MapZoomControls() }
            var ready by remember { mutableStateOf(false) }
            val events = NativeMapCallbacks({}, { ready = true }, { failed = true }, {}, {}, {})
            if (apiKey.isNotBlank() && !failed) MapLibreMapView(apiKey, null, events, pins, null,
                SoundScapeTheme.colors.primary.toArgb(), zoom, Modifier.fillMaxSize(),
                journey = pins.map { it.coordinates }, editorPreview = editorPreview)
            if (ready && !failed) MapAttribution() else RouteDiagram(pins.map { it.coordinates })
        }
    }
}

internal fun Style.addEditorRoute(points: List<GeoPoint>, color: Int) {
    val coordinates = points.map { Point.fromLngLat(it.longitude, it.latitude) }
    if (coordinates.size >= 2) {
        addSource(GeoJsonSource("editor-route-line", LineString.fromLngLats(coordinates)))
        addLayer(LineLayer("editor-route-outline", "editor-route-line").withProperties(
            lineColor(android.graphics.Color.WHITE), lineWidth(EDITOR_ROUTE_OUTLINE_WIDTH)))
        addLayer(LineLayer("editor-route-path", "editor-route-line").withProperties(
            lineColor(color), lineWidth(ROUTE_WIDTH)))
    }
    addSource(GeoJsonSource("editor-route-stops", FeatureCollection.fromFeatures(
        coordinates.map { Feature.fromGeometry(it) })))
    addLayer(CircleLayer("editor-route-dots", "editor-route-stops").withProperties(
        PropertyFactory.circleRadius(EDITOR_STOP_RADIUS), PropertyFactory.circleColor(color),
        PropertyFactory.circleStrokeColor(android.graphics.Color.WHITE), PropertyFactory.circleStrokeWidth(2f)))
}

private const val MERCATOR_LIMIT = 85.05112878
private const val FULL_TURN = 360.0

private fun projectedRoute(points: List<GeoPoint>): List<Offset> {
    var previous = points.first().longitude
    return points.map { point ->
        val longitude = previous + Math.IEEEremainder(point.longitude - previous, FULL_TURN)
        previous = longitude
        val latitude = point.latitude.coerceIn(-MERCATOR_LIMIT, MERCATOR_LIMIT)
        Offset(Math.toRadians(longitude).toFloat(), -asinh(tan(Math.toRadians(latitude))).toFloat())
    }
}

@Composable
private fun RouteDiagram(points: List<GeoPoint>) {
    val colors = SoundScapeTheme.colors
    val route = remember(points) { projectedRoute(points) }
    val start = Offset(route.minOf { it.x }, route.minOf { it.y })
    val end = Offset(route.maxOf { it.x }, route.maxOf { it.y })
    val span = end - start
    val labels = remember(colors) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.onPrimary.toArgb()
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
    }
    Canvas(Modifier.fillMaxSize().background(colors.surfaceAlt).semantics {
        contentDescription = "Схема маршрута, остановок: ${points.size}"
    }) {
        val margin = 52.dp.toPx()
        val scale = minOf((size.width - margin) / span.x, (size.height - margin) / span.y)
            .takeIf { it.isFinite() && it > 0 } ?: 1f
        val positions = route.map { center + (it - (start + end) / 2f) * scale }
        val dash = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx()))
        positions.zipWithNext { a, b -> drawLine(colors.primary, a, b, 2.dp.toPx(), pathEffect = dash) }
        labels.textSize = 12.sp.toPx()
        positions.forEachIndexed { index, point ->
            drawCircle(colors.surface, 16.dp.toPx(), point)
            drawCircle(colors.primary, 14.dp.toPx(), point)
            val baseline = point.y - (labels.ascent() + labels.descent()) / 2f
            drawContext.canvas.nativeCanvas.drawText((index + 1).toString(), point.x, baseline, labels)
        }
    }
}
