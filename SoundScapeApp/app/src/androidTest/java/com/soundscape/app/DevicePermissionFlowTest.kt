package com.soundscape.app

import android.Manifest
import android.content.Intent
import android.app.UiAutomation
import android.view.accessibility.AccessibilityNodeInfo
import android.accessibilityservice.AccessibilityServiceInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import android.view.View
import android.view.ViewGroup
import com.soundscape.app.core.domain.model.DiscoveryPreferences
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeofenceRadius
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.MusicGeofence
import com.soundscape.app.core.domain.model.MusicPlace
import com.soundscape.app.debug.DeviceAcceptanceResources
import com.soundscape.app.device.canMonitorPlaces
import dagger.hilt.android.EntryPointAccessors
import java.net.URI
import java.util.UUID
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onSubscription
import org.junit.Assert.assertEquals
import com.soundscape.app.device.FusedDeviceLocation
import com.soundscape.app.device.hasPermission
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import com.soundscape.app.core.domain.model.DeviceAccess
import kotlin.math.abs
import org.junit.Assert.assertTrue
import com.soundscape.app.presentation.R as PresentationR
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView

/** Runs against the real map route on a fresh isolated fixture installation. */
class DevicePermissionFlowTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun nearbyOpensTheLocalPostgisPinOnMapLibre() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("integrationNearby") == "true")
        check(BuildConfig.SUPABASE_URL == "https://10.0.2.2:56431/")
        check(BuildConfig.MAPTILER_API_KEY.isBlank())
        val context = instrumentation.targetContext
        check(context.hasPermission(Manifest.permission.ACCESS_FINE_LOCATION))
        verifyLocalTls()
        val city = "Integration Nearby City"
        val pin = "Integration Nearby Public Pin"
        val pinId = "1a010101-0000-4000-8000-000000000003"

        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)).use { scenario ->
            compose.onNodeWithText(context.getString(PresentationR.string.nav_map)).performClick()
            val close = compose.onNodeWithText("Вернуться к карте")
            close.assertDoesNotExist()
            compose.onNodeWithContentDescription(context.getString(PresentationR.string.map_nearby)).performClick()
            close.assertDoesNotExist()
            compose.onNodeWithText(city).assertDoesNotExist()
            compose.onNodeWithText(pin).assertDoesNotExist()
            val point = LatLng(52.531, 13.41)
            var localMap: MapLibreMap? = null
            scenario.onActivity { activity ->
                val mapView = checkNotNull(findMapView(activity.window.decorView))
                mapView.getMapAsync {
                    it.moveCamera(CameraUpdateFactory.newLatLngZoom(point, 15.0))
                    localMap = it
                }
            }
            compose.waitUntil(20_000) {
                compose.runOnUiThread {
                    val map = localMap ?: return@runOnUiThread false
                    map.queryRenderedFeatures(map.projection.toScreenLocation(point), "soundscape-places")
                        .any { it.id() == pinId }
                }
            }
            close.assertDoesNotExist()
            scenario.onActivity { activity ->
                val view = checkNotNull(findMapView(activity.window.decorView))
                val xy = checkNotNull(localMap).projection.toScreenLocation(point)
                val time = android.os.SystemClock.uptimeMillis()
                listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP).forEach { action ->
                    val event = android.view.MotionEvent.obtain(time, time, action, xy.x, xy.y, 0)
                    view.dispatchTouchEvent(event)
                    event.recycle()
                }
            }
            val kind = hasText(context.getString(PresentationR.string.map_card_pin))
            compose.waitUntil(15_000) { compose.onAllNodes(kind).fetchSemanticsNodes().isNotEmpty() }
            compose.waitUntil(10_000) {
                compose.runOnUiThread {
                    val map = localMap ?: return@runOnUiThread false
                    map.queryRenderedFeatures(map.projection.toScreenLocation(point), "soundscape-focused-place-pin")
                        .any { it.id() == pinId }
                }
            }
        }
    }

    @Test fun publishedCityResolvesItsOfficialPlaylistThroughTheAppGraph() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("integrationNearby") == "true")
        check(BuildConfig.SUPABASE_URL == "https://10.0.2.2:56431/")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val ports = EntryPointAccessors.fromApplication(context, DeviceAcceptanceResources::class.java)
        val cityId = UUID.fromString("1a010102-0000-4000-8000-000000000001")
        val playlistId = UUID.fromString("1a010103-0000-4000-8000-000000000001")
        val feature = ports.mapContent().place("eq.$cityId")
        assertEquals(200, feature.code())
        assertEquals(cityId.toString(), feature.body()?.features?.single()?.properties?.id)
        val official = ports.mapContent().officialPlaylist("eq.$cityId")
        assertEquals(200, official.code())
        assertEquals(playlistId.toString(), official.body()?.single()?.id)
        val card = ports.cards().getPlace(cityId)
        assertTrue("Expected published CITY card, got $card", card is DomainResult.Success)
        assertEquals(playlistId, (card as DomainResult.Success).value.playlistId)
    }

    @Test fun shakeListenerFollowsTheVisibleMapLifecycle() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val ports = EntryPointAccessors.fromApplication(context, DeviceAcceptanceResources::class.java)
        val motion = ports.motion()
        val settings = ports.settings()
        val original = runBlocking { settings.preferences.first() }
        fun expectListeners(count: Int) = compose.waitUntil(20_000) { motion.registeredListeners.value == count }

        assumeTrue("Requires an emulator or device with acceleration sensors",
            runBlocking { motion.shakeAccess.first() } == DeviceAccess.AVAILABLE)
        try {
            runBlocking { settings.update(original.copy(shakeEnabled = true, geofencingEnabled = false)) }
            ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)).use { scenario ->
                compose.onNodeWithText(context.getString(PresentationR.string.nav_map)).performClick()
                expectListeners(1)
                compose.onNodeWithContentDescription(context.getString(PresentationR.string.map_filters)).performClick()
                expectListeners(0)
                compose.onNodeWithText(context.getString(PresentationR.string.map_panel_done)).performClick()
                expectListeners(1)

                scenario.moveToState(Lifecycle.State.CREATED)
                expectListeners(0)
                scenario.moveToState(Lifecycle.State.RESUMED)
                expectListeners(1)
                scenario.recreate()
                expectListeners(1)

                compose.onNodeWithText(context.getString(PresentationR.string.nav_music)).performClick()
                expectListeners(0)
                compose.onNodeWithText(context.getString(PresentationR.string.nav_map)).performClick()
                expectListeners(1)
                runBlocking { settings.update(original.copy(shakeEnabled = false, geofencingEnabled = false)) }
                expectListeners(0)
            }
        } finally {
            runBlocking { settings.update(original) }
        }
    }

    private fun verifyLocalTls() {
        val url = URI(BuildConfig.SUPABASE_URL).resolve("rest/v1/").toURL()
        val connection = url.openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 5_000
            connection.readTimeout = 5_000
            assertEquals("Fixture HTTPS preflight", 200, connection.responseCode)
        } finally {
            connection.disconnect()
        }
    }

    private fun findMapView(view: View): MapView? {
        if (view is MapView) return view
        if (view !is ViewGroup) return null
        return (0 until view.childCount).firstNotNullOfOrNull { findMapView(view.getChildAt(it)) }
    }

    @Test fun shakeSharesOneNativeListenerAndUnregistersAfterTheLastCollector() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val ports = EntryPointAccessors.fromApplication(context, DeviceAcceptanceResources::class.java)
        val motion = ports.motion()
        val secondSubscribed = CompletableDeferred<Unit>()
        val first = launch(Dispatchers.Main) { motion.events.collect {} }
        val second = launch(Dispatchers.Main) {
            motion.events.onSubscription { secondSubscribed.complete(Unit) }.collect {}
        }
        try {
            withTimeout(5_000) { secondSubscribed.await() }
            if (motion.shakeAccess.first() == DeviceAccess.AVAILABLE) {
                withTimeout(5_000) { motion.registeredListeners.first { it == 1 } }
                first.cancelAndJoin()
                assertEquals(1, motion.registeredListeners.value)
            } else {
                assertEquals(0, motion.registeredListeners.value)
            }
        } finally {
            first.cancelAndJoin()
            second.cancelAndJoin()
        }
        withTimeout(5_000) { motion.registeredListeners.first { it == 0 } }
        Unit
    }

    @Test fun fusedProviderReturnsTheControlledEmulatorFix() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("controlledDeviceLocation") == "true")
        check(BuildConfig.SUPABASE_URL == "https://soundscape-device-fixture.invalid/")
        check(BuildConfig.MAPTILER_API_KEY.isBlank())
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.hasPermission(Manifest.permission.ACCESS_FINE_LOCATION))

        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)).use {
            val result = runBlocking { FusedDeviceLocation(context).currentLocation() }
            assertTrue("Expected controlled location, got ${result::class.simpleName}", result is DomainResult.Success)
            val fix = (result as DomainResult.Success).value
            assertTrue(abs(fix.latitude - 52.52) < 0.02)
            assertTrue(abs(fix.longitude - 13.41) < 0.02)
        }
    }

    @Test fun googleGeofencingApiRegistersAndRemovesAllThreeSupportedRadii() {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue(arguments.getString("controlledGeofencing") == "true")
        val fixtureUrl = if (arguments.getString("integrationNearby") == "true") {
            "https://10.0.2.2:56431/"
        } else "https://soundscape-device-fixture.invalid/"
        check(BuildConfig.SUPABASE_URL == fixtureUrl)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.canMonitorPlaces())
        val ports = EntryPointAccessors.fromApplication(context, DeviceAcceptanceResources::class.java)
        val point = (GeoPoint.create(52.52, 13.41) as DomainResult.Success).value
        val place = MusicPlace(UUID.randomUUID(), "Device fixture", point)
        runBlocking {
            val settings = ports.settings()
            val old = settings.preferences.first()
            val monitor = ports.monitor()
            try {
                for (radius in GeofenceRadius.entries) {
                    assertEquals(DomainResult.Success(Unit), settings.update(DiscoveryPreferences(true, radius)))
                    val registration = monitor.replace(listOf(MusicGeofence(place, radius)))
                    assertEquals(
                        "Google Geofencing add status=${monitor.lastAddStatusCode}, radius=${radius.meters}",
                        DomainResult.Success(Unit),
                        registration,
                    )
                    assertEquals(1, monitor.registrationCount.value)
                }
                assertEquals(DomainResult.Success(Unit), monitor.replace(emptyList()))
                assertEquals(0, monitor.registrationCount.value)
            } finally {
                settings.update(old)
                monitor.replace(emptyList())
            }
        }
    }

    @Test fun mapOpensWithoutPermissionAndNearbyExplainsBeforeAnAndroidRequest() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("deviceFixture") == "true")
        check(BuildConfig.SUPABASE_URL == "https://soundscape-device-fixture.invalid/")
        check(BuildConfig.MAPTILER_API_KEY.isBlank())
        val context = instrumentation.targetContext
        check(!context.hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION))

        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)).use {
            compose.onNodeWithText(context.getString(PresentationR.string.nav_map)).performClick()
            val explanation = compose.onNodeWithText(context.getString(PresentationR.string.map_permission_explain_message))
            explanation.assertDoesNotExist()
            compose.onNodeWithContentDescription(context.getString(PresentationR.string.map_nearby)).performClick()
            explanation.assertIsDisplayed()
            compose.onNodeWithContentDescription(context.getString(PresentationR.string.map_card_close)).performClick()
            explanation.assertDoesNotExist()
            compose.onNodeWithContentDescription(context.getString(PresentationR.string.map_nearby)).assertIsDisplayed()
            assertFalse(context.hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION))
            compose.onNodeWithContentDescription(context.getString(PresentationR.string.map_nearby)).performClick()
            compose.onNodeWithText(context.getString(PresentationR.string.map_permission_proceed)).performClick()
            val automation = instrumentation.uiAutomation
            automation.serviceInfo = automation.serviceInfo.apply {
                flags = flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                    AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            }
            compose.waitUntil(timeoutMillis = 15_000) { denyPermission(automation) }
            compose.onNodeWithText(context.getString(PresentationR.string.map_permission_denied_title)).assertIsDisplayed()
            assertFalse(context.hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    private fun denyPermission(automation: UiAutomation): Boolean {
        val windows = listOfNotNull(automation.rootInActiveWindow) + automation.windows.mapNotNull { it.root }
        return windows.any { root ->
            val owner = root.packageName.toString()
            if (!owner.endsWith("permissioncontroller")) return@any false
            val byId = root.findAccessibilityNodeInfosByViewId("$owner:id/permission_deny_button")
            val byText = listOf("Don’t allow", "Don't allow", "Запретить")
                .flatMap { root.findAccessibilityNodeInfosByText(it) }
            (byId + byText).any { node ->
                generateSequence(node) { it.parent }.firstOrNull { it.isClickable }
                    ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
            }
        }
    }

}
