package com.soundscape.app

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeMode
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.ThemeOptions
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.presentation.R as PresentationR
import com.soundscape.app.presentation.map.CoordinatePickerScreen
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView

class CoordinatePickerLiveMapTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun rendersLiveTilesAndConfirmsTheMovedPoint() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("ss11LiveTiles") == "true")
        require(BuildConfig.MAPTILER_API_KEY.isNotBlank()) { "MapTiler configuration is missing" }
        val initial = (GeoPoint.create(48.860642178, 2.337642961) as DomainResult.Success).value
        var result: GeoPoint? = null
        compose.setContent {
            SoundScapeTheme(ThemeOptions(mode = SoundScapeMode.Light)) {
                CoordinatePickerScreen(
                    BuildConfig.MAPTILER_API_KEY, initial,
                    locate = { error("Live map verification uses only manual selection") },
                    onCancel = {},
                    onConfirm = { result = it },
                )
            }
        }
        val confirm = compose.activity.getString(PresentationR.string.coordinate_picker_continue)
        waitForConfirmation(confirm)
        val view = compose.runOnUiThread { requireNotNull(findMap(compose.activity.window.decorView)) }
        val map = requireNotNull(readMap(view))
        waitForRenderedTiles(view, map)
        capture("ss11-maptiler-light.png")

        val zoomIn = compose.activity.getString(PresentationR.string.map_zoom_increase)
        val zoomBefore = compose.runOnUiThread { map.cameraPosition.zoom }
        compose.onNodeWithContentDescription(zoomIn).performClick()
        compose.waitUntil(10_000) { compose.runOnUiThread { map.cameraPosition.zoom > zoomBefore } }
        waitForConfirmation(confirm)
        compose.onNodeWithTag("ss11-map").performTouchInput { swipe(center, centerLeft, 350) }
        waitForConfirmation(confirm)
        compose.onNodeWithText(confirm).performClick()
        compose.runOnIdle { assertTrue(requireNotNull(result) != initial) }
        waitForRenderedTiles(view, map)
        capture("ss11-maptiler-moved.png")
    }

    private fun waitForConfirmation(label: String) {
        compose.waitUntil(45_000) {
            compose.onAllNodes(hasText(label) and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun readMap(view: MapView): MapLibreMap? {
        var map: MapLibreMap? = null
        compose.runOnUiThread { view.getMapAsync { map = it } }
        compose.waitUntil(15_000) { compose.runOnUiThread { map?.style?.isFullyLoaded == true } }
        return map
    }

    private fun waitForRenderedTiles(view: MapView, map: MapLibreMap) {
        val rendered = AtomicBoolean(false)
        val listener = MapView.OnDidFinishRenderingFrameListener { full, _, _ ->
            if (full && map.style?.sources?.isNotEmpty() == true) rendered.set(true)
        }
        compose.runOnUiThread {
            view.addOnDidFinishRenderingFrameListener(listener)
            map.triggerRepaint()
        }
        try {
            compose.waitUntil(45_000) { rendered.get() }
        } finally {
            compose.runOnUiThread { view.removeOnDidFinishRenderingFrameListener(listener) }
        }
    }

    private fun findMap(view: View): MapView? = when (view) {
        is MapView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findMap(view.getChildAt(it)) }
        else -> null
    }

    private fun capture(name: String) {
        val runner = InstrumentationRegistry.getInstrumentation()
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        val output = File(runner.targetContext.cacheDir, name)
        output.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        image.recycle()
    }
}
