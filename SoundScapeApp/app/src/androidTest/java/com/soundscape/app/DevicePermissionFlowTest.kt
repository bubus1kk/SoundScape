package com.soundscape.app

import android.Manifest
import android.content.Intent
import android.app.UiAutomation
import android.view.accessibility.AccessibilityNodeInfo
import android.accessibilityservice.AccessibilityServiceInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.domain.model.DiscoveryPreferences
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeofenceRadius
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.MusicGeofence
import com.soundscape.app.core.domain.model.MusicPlace
import com.soundscape.app.debug.DeviceAcceptanceResources
import com.soundscape.app.device.canMonitorPlaces
import dagger.hilt.android.EntryPointAccessors
import java.util.UUID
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

/** Runs against the real map route on a fresh isolated fixture installation. */
class DevicePermissionFlowTest {
    @get:Rule val compose = createEmptyComposeRule()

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
        assumeTrue(InstrumentationRegistry.getArguments().getString("controlledGeofencing") == "true")
        check(BuildConfig.SUPABASE_URL == "https://soundscape-device-fixture.invalid/")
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
            val explanation = compose.onNodeWithText(context.getString(R.string.device_permission_nearby))
            explanation.assertDoesNotExist()
            compose.onNodeWithContentDescription(context.getString(PresentationR.string.map_nearby)).performClick()
            explanation.assertIsDisplayed()
            compose.onNodeWithText(context.getString(R.string.device_cancel)).performClick()
            explanation.assertDoesNotExist()
            compose.onNodeWithContentDescription(context.getString(PresentationR.string.map_nearby)).assertIsDisplayed()
            assertFalse(context.hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION))
            compose.onNodeWithContentDescription(context.getString(PresentationR.string.map_nearby)).performClick()
            compose.onNodeWithText(context.getString(R.string.device_continue)).performClick()
            val automation = instrumentation.uiAutomation
            automation.serviceInfo = automation.serviceInfo.apply {
                flags = flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                    AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            }
            compose.waitUntil(timeoutMillis = 15_000) { denyPermission(automation) }
            compose.onNodeWithText(context.getString(PresentationR.string.map_nearby_permission)).assertIsDisplayed()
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
