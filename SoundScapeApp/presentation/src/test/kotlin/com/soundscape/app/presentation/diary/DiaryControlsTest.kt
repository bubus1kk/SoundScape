package com.soundscape.app.presentation.diary

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.presentation.R
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w420dp-h920dp")
class DiaryControlsTest {
    @get:Rule val ui = createComposeRule()

    private fun text(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    @Test fun tabsPeriodAndQueryRemainIndependent() {
        val map = mutableStateOf(false)
        val search = mutableStateOf(false)
        val query = mutableStateOf("")
        val period = mutableStateOf<String?>("2026-01")
        ui.setContent {
            SoundScapeTheme {
                DiaryControls(map.value, { map.value = it }, search.value, { search.value = true },
                    query.value, { query.value = it }, period.value, { period.value = it },
                    listOf(YearMonth.of(2026, 1)))
            }
        }
        ui.onNodeWithText(text(R.string.diary_map)).performClick()
        ui.runOnIdle { assertEquals(true, map.value) }
        ui.onNodeWithText(text(R.string.diary_timeline)).performClick()
        ui.onNodeWithContentDescription(text(R.string.diary_period)).performClick()
        ui.onNodeWithText(text(R.string.diary_all_dates)).performClick()
        ui.onNodeWithContentDescription(text(R.string.diary_search)).performClick()
        ui.onNodeWithText(text(R.string.diary_search_hint)).performTextInput("Lake")
        ui.runOnIdle {
            assertEquals("Lake", query.value)
            assertEquals(false, map.value)
            assertEquals(null, period.value)
        }
        ui.onNodeWithContentDescription(text(R.string.diary_clear)).performClick()
        ui.runOnIdle { assertEquals("", query.value) }
    }

    @Test fun inaccessibleEntriesNeverExposeEditing() {
        val state = mutableStateOf(EntryUi(problem = EntryProblem.Guest))
        val events = mutableListOf<String>()
        val actions = EntryActions({ events.add("back") }, { events.add("retry") }, { events.add("login") },
            { error("Unexpected edit") }, { error("Unexpected delete") }, {}, {})
        ui.setContent {
            SoundScapeTheme {
                DiaryEntryScreen(state.value, actions, "", true, { _, _, _ -> }, { null })
            }
        }
        ui.onNodeWithText(text(R.string.diary_sign_in)).performClick()
        state.value = EntryUi(problem = EntryProblem.Offline)
        ui.onNodeWithText(text(R.string.entry_return)).performClick()
        state.value = EntryUi(problem = EntryProblem.Missing)
        ui.onNodeWithText(text(R.string.entry_denied)).assertExists()
        state.value = EntryUi(problem = EntryProblem.Failed)
        ui.onNodeWithText(text(R.string.diary_retry)).performClick()
        ui.runOnIdle { assertEquals(listOf("login", "back", "retry"), events) }
    }
}
