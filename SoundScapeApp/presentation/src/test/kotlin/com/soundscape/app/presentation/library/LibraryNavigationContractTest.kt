package com.soundscape.app.presentation.library

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.MusicJourney
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.home.HomeLayout
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w420dp-h920dp")
class LibraryNavigationContractTest {
    @get:Rule val ui = createComposeRule()

    private fun text(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    @Test fun ownJourneyOpensByIdOnEveryLayout() {
        val owner = LibraryOwner(UUID.randomUUID(), UUID.randomUUID())
        val journey = MusicJourney(UUID.randomUUID(), owner.account, "Route", Visibility.PRIVATE, emptyList(), 1)
        val state = LibraryState(owner, mapOf(LibrarySource.Journeys to LibraryPage(
            items = listOf(LibraryItem.Journey(journey)), loading = false, nextOffset = null)))
        val opened = mutableListOf<UUID>()
        val actions = LibraryActions({}, {}, {}, {}, {}, { error("Unexpected autoplay") }, {}, { _, _ -> },
            openJourney = { opened.add(it) })
        val layout = mutableStateOf(HomeLayout.Portrait)
        ui.setContent {
            SoundScapeTheme {
                LibraryScreen(state, layout.value, false, actions, { _, _ -> }, false)
            }
        }
        HomeLayout.entries.forEach {
            layout.value = it
            ui.onNodeWithText(journey.title).performScrollTo().performClick()
        }
        ui.runOnIdle { assertEquals(HomeLayout.entries.map { journey.id }, opened) }
    }

    @Test fun guestsCanSignInFromAnEmptyLibrary() {
        var signIns = 0
        val actions = LibraryActions({}, {}, { signIns++ }, {}, {}, {}, {}, { _, _ -> })
        ui.setContent {
            SoundScapeTheme {
                LibraryScreen(LibraryState(), HomeLayout.Portrait, false, actions, { _, _ -> }, false)
            }
        }
        ui.onNodeWithText(text(R.string.library_sign_in)).performClick()
        ui.runOnIdle { assertEquals(1, signIns) }
    }
}
