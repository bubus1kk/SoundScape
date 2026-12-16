package com.soundscape.app.presentation.search

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.repository.GlobalSearch
import com.soundscape.app.core.domain.repository.GlobalSearchRepository
import com.soundscape.app.core.domain.repository.SearchCategory
import com.soundscape.app.core.domain.repository.SearchFacet
import com.soundscape.app.core.domain.repository.SearchFilters
import com.soundscape.app.core.domain.repository.SearchHit
import com.soundscape.app.core.domain.repository.SearchOption
import com.soundscape.app.core.domain.repository.SearchPlaceKind
import com.soundscape.app.presentation.R
import java.util.UUID
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w420dp-h920dp")
class SearchResultsContractTest {
    @get:Rule val ui = createComposeRule()

    private fun text(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    @Test fun recentQueriesEmptyResultsAndPlaceSelection() {
        val recent = listOf("River")
        val state = mutableStateOf(GlobalSearchState(history = recent))
        val repository = object : GlobalSearchRepository {
            override val history = flowOf(listOf("River"))
            override suspend fun rememberQuery(query: String) = Unit
            override suspend fun clearHistory() = Unit
            override suspend fun search(request: GlobalSearch, limit: Int, offset: Int) = error("No live search")
            override suspend fun options(facet: SearchFacet) = DomainResult.Success(emptyList<SearchOption>())
        }
        val model = GlobalSearchViewModel(SavedStateHandle(), repository)
        val place = SearchHit(SearchCategory.PLACE, UUID.randomUUID(), "Paris", "France",
            null, null, SearchPlaceKind.PLACE)
        var selected: SearchHit? = null
        ui.setContent {
            SoundScapeTheme {
                GlobalSearchScreen(state.value, model, false, {}, { selected = it }) { _, _ -> }
            }
        }
        ui.onNodeWithText("River").assertExists()
        state.value = GlobalSearchState(historyError = true)
        ui.onNodeWithText(text(R.string.search_history_error)).assertExists()
        state.value = GlobalSearchState(query = "Par", filters = SearchFilters(onlyInApp = true),
            results = SearchResults(emptyList(), 0, false))
        ui.onNodeWithText(text(R.string.search_empty_filtered)).assertExists()
        state.value = GlobalSearchState(query = "Par", results = SearchResults(listOf(place), 1, true))
        ui.onNodeWithText(text(R.string.search_more)).assertExists()
        ui.onNodeWithText(place.title).performClick()
        ui.runOnIdle { assertEquals(place, selected) }
    }
}
