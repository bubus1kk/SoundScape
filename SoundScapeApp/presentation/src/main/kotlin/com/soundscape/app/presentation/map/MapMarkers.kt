package com.soundscape.app.presentation.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.soundscape.app.presentation.R
import androidx.core.graphics.PathParser
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.MapPlace
import java.util.UUID
import kotlin.math.roundToInt
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

internal class MapMarkers(
    style: Style, context: Context, primary: Int, selectedColor: Int, hasGlyphs: Boolean,
) {
    private val source = GeoJsonSource(SOURCE, GeoJsonOptions().withCluster(true)
        .withClusterRadius(48).withClusterMaxZoom(16))
    private val focusSource = GeoJsonSource(FOCUS_SOURCE)
    private var drawn: List<MapMarker>? = null
    private var focused: MapMarker? = null
    private val cluster = Expression.has("point_count")
    private val pinLayer = SymbolLayer(PLACES, SOURCE)

    init {
        style.addSource(source)
        style.addSource(focusSource)
        style.addLayer(CircleLayer(CLUSTERS, SOURCE).withFilter(cluster).withProperties(
            PropertyFactory.circleRadius(CLUSTER_RADIUS_DP),
            PropertyFactory.circleColor(primary),
            PropertyFactory.circleStrokeColor(Color.WHITE),
            PropertyFactory.circleStrokeWidth(CLUSTER_STROKE_DP),
        ))
        // The local background style has no glyph source. A text layer can prevent cluster tiles from rendering.
        if (hasGlyphs) {
            style.addLayer(SymbolLayer(COUNTS, SOURCE).withFilter(cluster).withProperties(
                PropertyFactory.textField(Expression.toString(Expression.get("point_count_abbreviated"))),
                PropertyFactory.textFont(arrayOf("Noto Sans Regular")),
                PropertyFactory.textSize(COUNT_TEXT_DP),
                PropertyFactory.textColor(Color.WHITE),
                PropertyFactory.textAllowOverlap(true),
            ))
        }
        val density = context.resources.displayMetrics.density
        style.addImage(PIN_ICON, mapPin(context, density, primary))
        style.addImage(SELECTED_PIN_ICON, mapPin(context, density, selectedColor))
        style.addLayer(pinLayer.withFilter(Expression.not(cluster)).withProperties(
            PropertyFactory.iconImage(PIN_ICON),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
        ))
        style.addLayer(SymbolLayer(FOCUS, FOCUS_SOURCE).withProperties(
            PropertyFactory.iconImage(SELECTED_PIN_ICON),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
        ))
    }

    fun update(places: List<MapMarker>) {
        if (drawn == places) return
        drawn = places
        source.setGeoJson(FeatureCollection.fromFeatures(places.map(MapMarker::asFeature)))
    }

    fun select(place: MapMarker?) {
        if (focused == place) return
        focused = place
        focusSource.setGeoJson(FeatureCollection.fromFeatures(listOfNotNull(place?.asFeature())))
    }

    fun click(map: MapLibreMap, at: LatLng, touchSlop: Float, select: (UUID?) -> Unit): Boolean {
        val screen = map.projection.toScreenLocation(at)
        val box = RectF(screen.x - touchSlop, screen.y - touchSlop, screen.x + touchSlop, screen.y + touchSlop)
        val feature = map.queryRenderedFeatures(box, PLACES, CLUSTERS).firstOrNull()
        return dispatchMarkerClick(feature, source::getClusterExpansionZoom, select) { point, zoom ->
            map.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(point.latitude(), point.longitude()), zoom))
        }
    }

    private companion object {
        const val SOURCE = "soundscape-places"
        const val CLUSTERS = "soundscape-clusters"
        const val COUNTS = "soundscape-cluster-counts"
        const val PLACES = "soundscape-places"
        const val FOCUS_SOURCE = "soundscape-focused-place"
        const val FOCUS = "soundscape-focused-place-pin"
        const val PIN_ICON = "soundscape-music-pin"
        const val SELECTED_PIN_ICON = "soundscape-selected-music-pin"
        const val CLUSTER_RADIUS_DP = 21f
        const val CLUSTER_STROKE_DP = 1.5f
        const val COUNT_TEXT_DP = 13f
    }
}

/** Routes a rendered feature to selection or cluster expansion. */
internal fun dispatchMarkerClick(
    feature: Feature?,
    expansionZoom: (Feature) -> Int,
    select: (UUID?) -> Unit,
    expand: (Point, Double) -> Unit,
): Boolean {
    if (feature?.hasProperty("cluster_id") == true) {
        val point = feature.geometry() as? Point ?: return false
        val zoom = expansionZoom(feature)
        if (zoom >= 0) expand(point, zoom.toDouble())
    } else {
        select(feature?.id()?.let(UUID::fromString))
    }
    return feature != null
}

internal data class MapMarker(val id: UUID, val coordinates: GeoPoint)

internal fun MapPlace.marker() = MapMarker(id, coordinates)

internal fun MapMarker.asFeature(): Feature =
    Feature.fromGeometry(Point.fromLngLat(coordinates.longitude, coordinates.latitude), null, id.toString())

private fun mapPin(context: Context, density: Float, primary: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(
        (PIN_WIDTH_DP * density).roundToInt(), (PIN_HEIGHT_DP * density).roundToInt(), Bitmap.Config.ARGB_8888,
    )
    val canvas = Canvas(bitmap)
    canvas.scale(density, density)
    val outline = PathParser.createPathFromPathData(PIN_OUTLINE)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = primary }
    canvas.drawPath(outline, paint)
    paint.apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = PIN_STROKE_DP
        strokeJoin = Paint.Join.ROUND
    }
    canvas.drawPath(outline, paint)
    context.getDrawable(R.drawable.ic_music)?.mutate()?.apply {
        setTint(Color.WHITE)
        setBounds(NOTE_LEFT, NOTE_TOP, NOTE_LEFT + NOTE_SIZE, NOTE_TOP + NOTE_SIZE)
        draw(canvas)
    }
    return bitmap
}

private const val NOTE_LEFT = 11
private const val NOTE_TOP = 10
private const val NOTE_SIZE = 23
private const val PIN_WIDTH_DP = 45
private const val PIN_HEIGHT_DP = 51
private const val PIN_STROKE_DP = 2.76923f
private const val PIN_OUTLINE = "M22.5 3C33.75 3 42.4038 11.6538 42.4038 22.9038" +
    "C42.4038 34.1538 30.2885 39.3462 22.5 48C14.7115 39.3462 2.59615 34.1538 2.59615 22.9038" +
    "C2.59615 11.6538 11.25 3 22.5 3Z"
