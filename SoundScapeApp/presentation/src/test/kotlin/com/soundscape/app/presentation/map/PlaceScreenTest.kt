package com.soundscape.app.presentation.map

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.MapPlace
import com.soundscape.app.core.domain.model.MapPlaceKind
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.home.HomeLayout
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w420dp-h920dp")
class PlaceScreenTest {
    @get:Rule val ui = createComposeRule()

    private fun text(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    @Test fun missingConfigurationKeepsSearchAndProfileUsable() {
        val events = mutableListOf<String>()
        ui.setContent {
            SoundScapeTheme {
                MapScreen("", null, true, { events.add("search") }, { events.add("profile") })
            }
        }
        ui.onNodeWithText(text(R.string.map_config_missing)).assertExists()
        ui.onNodeWithContentDescription(text(R.string.search_title)).performClick()
        ui.onNodeWithContentDescription(text(R.string.map_open_profile)).performClick()
        ui.runOnIdle { assertEquals(listOf("search", "profile"), events) }
    }

    @Test fun failedMapCanRetryWithoutOpeningPlaces() {
        var retries = 0
        ui.setContent {
            SoundScapeTheme {
                Box {
                    MapPlacesError({ retries++ })
                    MapAttribution()
                }
            }
        }
        ui.onNodeWithText(text(R.string.map_attribution_osm)).assertExists()
        ui.onNodeWithText(text(R.string.map_retry)).performClick()
        ui.runOnIdle { assertEquals(1, retries) }
    }

    @Test fun privatePinEditingRequiresBothAccountAndOwnLayer() {
        val id = UUID.randomUUID()
        val account = MapAccount(UUID.randomUUID(), UUID.randomUUID())
        var edited: UUID? = null
        val actions = MapDeviceActions(id, null, null, false, false, MapPlaceKind.PIN,
            null, { false }, {}, HomeLayout.Tablet, { _, _ -> }, null, { edited = it }, 0, "", null, {})
        assertNull(actions.editOwnPin(false, account))
        assertNull(actions.editOwnPin(true, null))
        actions.editOwnPin(true, account)?.invoke(id)
        assertEquals(id, edited)
    }

    @Test fun placePhotoAndMusicReturnToMapWithoutAutoplay() {
        val point = (GeoPoint.create(48.8, 2.3) as DomainResult.Success).value
        val place = MapPlace(UUID.randomUUID(), MapPlaceKind.PIN, "Lake", point)
        val track = Track(UUID.randomUUID(), "Recording", "Artist", 123.seconds, TrackAvailability.IN_APP)
        val events = mutableListOf<String>()
        val layout = mutableStateOf(HomeLayout.Portrait)
        ui.setContent {
            SoundScapeTheme {
                PlacePage(place, layout.value, { _, _ -> }, { events.add("back") }, null, null, "") {
                    RelatedTrack(track) { events.add(it.title) }
                }
            }
        }
        ui.onNodeWithText(place.title).assertExists()
        layout.value = HomeLayout.Tablet
        ui.onNodeWithText(track.title).performScrollTo().assertExists()
        ui.runOnIdle { assertEquals(emptyList<String>(), events) }
        ui.onNodeWithContentDescription(text(R.string.map_play)).performClick()
        ui.onNodeWithContentDescription(text(R.string.map_card_close)).performClick()
        ui.runOnIdle { assertEquals(listOf(track.title, "back"), events) }
    }
}
