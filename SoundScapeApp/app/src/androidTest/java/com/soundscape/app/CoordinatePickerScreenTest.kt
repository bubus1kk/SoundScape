package com.soundscape.app

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.activity.ComponentActivity
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeMode
import com.soundscape.app.core.designsystem.ui.theme.ThemeOptions
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.presentation.R as PresentationR
import com.soundscape.app.presentation.map.CoordinatePickerLocation
import com.soundscape.app.presentation.map.CoordinatePickerScreen
import java.io.File
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.maplibre.android.module.http.HttpRequestUtil

class CoordinatePickerScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun unavailableTilesAllowRetryAndCancelWithoutRequestingLocationOrReturningAPoint() {
        var cancelled = false
        compose.setContent {
            SoundScapeTheme {
                CoordinatePickerScreen(
                    apiKey = "",
                    initialPoint = null,
                    locate = { error("Location requires an explicit user action") },
                    onCancel = { cancelled = true },
                    onConfirm = { error("A missing map must not produce a result") },
                )
            }
        }

        val failed = compose.activity.getString(PresentationR.string.coordinate_picker_failed)
        val retry = compose.activity.getString(PresentationR.string.map_retry)
        val confirm = compose.activity.getString(PresentationR.string.coordinate_picker_continue)
        val back = compose.activity.getString(PresentationR.string.profile_back)
        compose.waitUntil(20_000) { compose.onAllNodesWithText(failed).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(confirm).assertDoesNotExist()
        compose.onNodeWithText(retry).performClick()
        compose.waitUntil(20_000) { compose.onAllNodesWithText(failed).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(failed).assertIsDisplayed()
        capture("ss11-map-unavailable.png")
        compose.onNodeWithContentDescription(back).performClick()
        compose.runOnIdle { assertTrue(cancelled) }
    }

    @Test
    fun nativeMapAllowsManualSelectionAfterLocationDenialAndRestoresIt() {
        val restoration = StateRestorationTester(compose)
        val mapKey = mutableStateOf("")
        val themeMode = mutableStateOf(SoundScapeMode.Light)
        val initial = (GeoPoint.create(48.860642178, 2.337642961) as DomainResult.Success).value
        val results = mutableListOf<GeoPoint>()
        var locationCalls = 0
        restoration.setContent {
            SoundScapeTheme(ThemeOptions(mode = themeMode.value)) {
                key(mapKey.value) {
                    CoordinatePickerScreen(
                        mapKey.value, initial,
                        locate = {
                            when (++locationCalls) {
                                1 -> CoordinatePickerLocation.Denied
                                else -> CoordinatePickerLocation.Unavailable
                            }
                        },
                        onCancel = {},
                        onConfirm = { results += it },
                    )
                }
            }
        }

        val failed = compose.activity.getString(PresentationR.string.coordinate_picker_failed)
        compose.waitUntil(20_000) { compose.onAllNodesWithText(failed).fetchSemanticsNodes().isNotEmpty() }
        compose.runOnIdle {
            installLocalStyle()
            mapKey.value = FIXTURE_KEY
        }
        val confirm = compose.activity.getString(PresentationR.string.coordinate_picker_continue)
        waitForConfirmation(confirm)
        compose.runOnIdle { assertEquals(0, locationCalls) }
        capture("ss11-native-map-fixture.png")

        val locate = compose.activity.getString(PresentationR.string.coordinate_picker_locate)
        compose.onNodeWithContentDescription(locate).performClick()
        compose.onNodeWithText(compose.activity.getString(PresentationR.string.coordinate_picker_location_denied))
            .assertIsDisplayed()
        capture("ss11-location-denied-fixture.png")
        compose.onNodeWithContentDescription(locate).performClick()
        compose.onNodeWithText(compose.activity.getString(PresentationR.string.coordinate_picker_location_unavailable))
            .assertIsDisplayed()
        compose.onNodeWithTag("ss11-map").performTouchInput { swipe(center, centerLeft, 350) }
        waitForConfirmation(confirm)
        compose.onNodeWithText(confirm).performClick()
        compose.runOnIdle { assertNotEquals(initial, results.single()) }

        compose.runOnIdle { themeMode.value = SoundScapeMode.Dark }
        restoration.emulateSavedInstanceStateRestore()
        waitForConfirmation(confirm)
        capture("ss11-selection-dark-fixture.png")
        compose.onNodeWithText(confirm).assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(results[0], results[1]) }
    }

    private fun waitForConfirmation(label: String) {
        compose.waitUntil(20_000) {
            compose.onAllNodes(hasText(label) and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun installLocalStyle() {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            if (request.url.host != "api.maptiler.com") chain.proceed(request)
            else if (request.url.queryParameter("key") != FIXTURE_KEY) {
                chain.proceed(request.newBuilder().header("User-Agent", "SoundScape-Android").build())
            } else {
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body(LOCAL_STYLE.toResponseBody("application/json".toMediaType())).build()
            }
        }.build()
        HttpRequestUtil.setOkHttpClient(client)
    }

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("ss11Evidence") != "true") return
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        val output = File(instrumentation.targetContext.cacheDir, name)
        output.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        image.recycle()
    }

    private companion object {
        const val FIXTURE_KEY = "ss11-local-style"
        const val LOCAL_STYLE = """
            {"version":8,"sources":{"fixture":{"type":"geojson","data":{"type":"Feature","properties":{},
             "geometry":{"type":"LineString","coordinates":[[2.307,48.856],[2.332,48.86],[2.356,48.852]]}}}},"layers":[
                {"id":"background","type":"background","paint":{"background-color":"#dae3d4"}},
                {"id":"fixture","type":"line","source":"fixture","paint":{"line-color":"#829fae","line-width":8}}
            ]}
        """
    }
}
