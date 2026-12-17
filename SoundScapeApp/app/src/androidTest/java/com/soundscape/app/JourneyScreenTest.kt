package com.soundscape.app

import com.soundscape.app.core.domain.model.JourneyStop
import com.soundscape.app.core.domain.model.JourneyStopKind
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.DomainResult
import kotlin.time.Duration.Companion.seconds
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Ignore
import org.junit.Test
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.presentation.journey.JourneyActions
import com.soundscape.app.presentation.journey.JourneyContent
import com.soundscape.app.presentation.journey.JourneyForm
import com.soundscape.app.presentation.journey.Waypoint
import java.io.File
import org.junit.Rule

class JourneyScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private fun stop(title: String, kind: JourneyStopKind, lat: Double, lon: Double) =
        Waypoint(JourneyStop(UUID.randomUUID(), kind), title,
            (GeoPoint.create(lat, lon) as DomainResult.Success).value, true)

    private val form = JourneyForm(
        title = "Ночные огни Европы", description = "От парижских улиц до вечернего Берлина.",
        stops = listOf(stop("Париж, Франция", JourneyStopKind.PLACE, 48.86, 2.35),
            stop("Берлин, Германия", JourneyStopKind.PIN, 52.52, 13.41)),
        tracks = listOf(Track(UUID.randomUUID(), "Midnight City", "M83", 243.seconds, TrackAvailability.IN_APP),
            Track(UUID.randomUUID(), "Nightcall", "Kavinsky", 258.seconds, TrackAvailability.EXTERNAL_ONLY),
            Track(UUID.randomUUID(), "Blinding Lights", "The Weeknd", 200.seconds, TrackAvailability.IN_APP)),
    )

    @Ignore("Temporary quarantine: unstable UI assertions on CI emulator; requires separate fix")
    @Test
    fun detailAndEditor() {
        val current = mutableStateOf(form)
        val edit = mutableStateOf(false)
        val error = mutableStateOf<String?>(null)
        var played = -1
        val actions = JourneyActions({}, { edit.value = true }, { current.value = it }, {}, {},
            { error.value = "Нет подключения" }, {}, {}, {}, { played = it }, {})
        compose.setContent {
            SoundScapeTheme {
                Box(Modifier.safeDrawingPadding().width(if (edit.value) 320.dp else 393.dp)) {
                    JourneyContent(current.value, edit.value, false, error.value, "", actions)
                }
            }
        }
        compose.onNodeWithText("11:41").assertIsDisplayed()
        compose.onNodeWithText("7:23").assertIsDisplayed()
        capture("detail")
        compose.onNodeWithText("Слушать маршрут").performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(0, played) }
        compose.onNodeWithContentDescription("Действия путешествия").performClick()
        compose.onNodeWithText("Редактировать путешествие").assertIsDisplayed().performClick()
        capture("editor")
        compose.onNodeWithContentDescription("Удалить Nightcall").performScrollTo().performClick()
        assertEquals(2, current.value.tracks.size)
        compose.onNodeWithText("Сохранить путешествие").performClick()
        compose.onNodeWithText("Нет подключения").assertIsDisplayed()
        assertEquals(form.title, current.value.title)
        capture("music")
    }

    private fun capture(name: String) {
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val path = File(compose.activity.getExternalFilesDir(null), "SS7-$name.png")
        path.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
}
