package com.soundscape.app

import android.graphics.Bitmap
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTestTag
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.MapPlace
import com.soundscape.app.core.domain.model.MapPlaceKind
import com.soundscape.app.core.domain.model.PlaylistSummary
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.presentation.home.HomeScreen
import com.soundscape.app.presentation.home.HomeAction
import com.soundscape.app.presentation.home.HomeFeed
import com.soundscape.app.presentation.home.HomeRecording
import com.soundscape.app.presentation.home.HomeShelf
import com.soundscape.app.presentation.home.HomeUiState
import com.soundscape.app.presentation.R as PresentationR
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.navigation.SoundScapeNavHost
import com.soundscape.app.navigation.currentHomeLayout
import java.io.File
import java.util.UUID
import kotlin.time.Duration.Companion.minutes
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class HomeScreenTest {
    @get:Rule val compose = createComposeRule()
    private fun text(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    @Test fun successfulEmptyDoesNotRenderLoadError() {
        compose.setContent { SoundScapeTheme { HomeScreen(HomeUiState.Empty(), {}, {}) } }
        scrollTo(text(PresentationR.string.home_empty))
        compose.onNodeWithText(text(PresentationR.string.home_empty)).assertIsDisplayed()
        compose.onNodeWithText(text(PresentationR.string.home_error)).assertDoesNotExist()
        compose.onNodeWithText(text(PresentationR.string.home_refresh_error)).assertDoesNotExist()
        compose.onNodeWithText(text(PresentationR.string.settings_retry)).assertExists()
    }

    @Test fun statesCachedEmptyAndRetryAreRendered() {
        val state = mutableStateOf<HomeUiState>(HomeUiState.Loading)
        var retries = 0
        compose.setContent { SoundScapeTheme { HomeScreen(state.value, { retries++ }, {}) } }
        compose.onNodeWithTag("home-feed").performScrollToNode(hasText("Музыка со всего мира"))
        compose.onNodeWithTag("home-loading").assertExists()
        compose.runOnIdle { state.value = HomeUiState.Error(DomainError.Network) }
        compose.onNodeWithTag("home-feed").performScrollToNode(hasText("Повторить"))
        compose.onNodeWithText("Повторить").performClick()
        compose.runOnIdle { assertEquals(1, retries) }
        compose.runOnIdle { state.value = HomeUiState.Empty(fromCache = true, refreshError = DomainError.Network) }
        compose.onNodeWithTag("home-feed").performScrollToNode(hasText("Опубликованных городов пока нет"))
        compose.onNodeWithText("Опубликованных городов пока нет").assertIsDisplayed()
        compose.onNodeWithText(text(PresentationR.string.home_cached_empty_description)).assertExists()
        compose.onNodeWithText(text(PresentationR.string.home_offline)).assertExists()
        val city = MapPlace(UUID.randomUUID(), MapPlaceKind.CITY, "Тестовый город",
            (GeoPoint.create(0.0, 0.0) as DomainResult.Success).value)
        compose.runOnIdle { state.value = HomeUiState.Content(listOf(city), fromCache = true,
            refreshError = DomainError.Network) }
        compose.onNodeWithTag("home-feed").performScrollToNode(hasText("Тестовый город"))
        compose.onNodeWithText("Тестовый город").assertIsDisplayed()
        compose.onNodeWithText(text(PresentationR.string.home_cache_offline)).assertExists()
    }

    @Test fun actionsAreTypedAndCityIdsSurviveWithOrWithoutPlaylist() {
        val cityId = UUID.fromString("11111111-1111-4111-8111-111111111111")
        val playlistId = UUID.fromString("22222222-2222-4222-8222-222222222222")
        val city = MapPlace(cityId, MapPlaceKind.CITY, "Тестовый город",
            (GeoPoint.create(0.0, 0.0) as DomainResult.Success).value, playlistId = playlistId)
        val state = mutableStateOf<HomeUiState>(HomeUiState.Content(listOf(city)))
        val actions = mutableListOf<HomeAction>()
        compose.setContent { SoundScapeTheme { HomeScreen(state.value, {}, actions::add) } }
        scrollTo(city.title)
        compose.onNodeWithText(city.title).performClick()
        compose.runOnIdle { state.value = HomeUiState.Content(listOf(city.copy(playlistId = null))) }
        compose.onNodeWithText(city.title).performClick()
        scrollTo(text(PresentationR.string.home_search))
        compose.onNodeWithContentDescription(text(PresentationR.string.home_profile)).performClick()
        compose.onNodeWithText(text(PresentationR.string.home_search)).performClick()
        compose.onNodeWithTag("home-feed").performScrollToNode(hasText(text(PresentationR.string.home_create)))
        compose.onNodeWithText(text(PresentationR.string.home_create)).performClick()
        compose.runOnIdle {
            assertEquals(listOf(
                HomeAction.City(cityId, playlistId), HomeAction.City(cityId, null),
                HomeAction.Profile, HomeAction.Search, HomeAction.CreatePlaylist,
            ), actions)
        }
    }

    @Test fun cachedEmptyDuringRefreshAndTimeoutRemainsEmpty() {
        val state = mutableStateOf<HomeUiState>(HomeUiState.Empty(fromCache = true, refreshing = true))
        compose.setContent { SoundScapeTheme { HomeScreen(state.value, {}, {}) } }
        scrollTo(text(PresentationR.string.home_empty))
        compose.onNodeWithText(text(PresentationR.string.home_cached_empty_description)).assertExists()
        compose.onNodeWithText(text(com.soundscape.app.core.designsystem.R.string.soundscape_loading))
            .assertIsNotEnabled()
        compose.runOnIdle {
            state.value = HomeUiState.Empty(fromCache = true, refreshError = DomainError.Timeout)
        }
        compose.onNodeWithText(text(PresentationR.string.home_timeout)).assertExists()
        compose.onNodeWithText(text(PresentationR.string.home_offline)).assertDoesNotExist()
        compose.onNodeWithText(text(PresentationR.string.home_cached_empty_description)).assertExists()
    }

    @Test fun timeoutAndServerErrorDoNotClaimConnectionLoss() {
        val state = mutableStateOf<HomeUiState>(HomeUiState.Error(DomainError.Timeout))
        compose.setContent { SoundScapeTheme { HomeScreen(state.value, {}, {}) } }
        scrollTo(text(PresentationR.string.home_error))
        compose.onNodeWithText(text(PresentationR.string.home_timeout)).assertExists()
        compose.onNodeWithText(text(PresentationR.string.home_offline)).assertDoesNotExist()
        compose.runOnIdle { state.value = HomeUiState.Error(DomainError.Server) }
        compose.onNodeWithText(text(PresentationR.string.home_refresh_error)).assertExists()
        compose.onNodeWithText(text(PresentationR.string.home_timeout)).assertDoesNotExist()
    }

    @Test fun wideRecentArtistDoesNotStartPlayback() {
        val track = Track(UUID.randomUUID(), "Трек", "Автор", 3.minutes, TrackAvailability.IN_APP)
        val recent = HomeFeed(recent = DomainResult.Success(listOf(HomeRecording(track.id, track))))
        val artists = ArtistTapProbe(compose)
        artists.setContent {
            SoundScapeTheme {
                HomeScreen(HomeUiState.Empty(), {}, {}, feed = recent,
                    layout = com.soundscape.app.presentation.home.HomeLayout.Landscape,
                    playRecording = { error("Artist tap started playback") })
            }
        }
        artists.check(track.artist, track.id)
    }

    @Test fun musicFeedPreservesPublicShelvesWhenHistoryIsEmptyAndOnRefreshError() {
        val artist = "Исполнитель тестового каталога"
        val recording = Track(UUID.randomUUID(), "Композиция из истории", artist, 3.minutes, TrackAvailability.IN_APP)
        val playlist = PlaylistSummary(UUID.randomUUID(), UUID.randomUUID(), "Публичная подборка", Visibility.PUBLIC,
            revision = 1, isEditorial = false)
        val feed = mutableStateOf(HomeFeed())
        val viewport = mutableStateOf<HomeUiState>(HomeUiState.Loading)
        val played = mutableListOf<HomeRecording>()
        val city = MapPlace(UUID.randomUUID(), MapPlaceKind.CITY, "Город из кеша",
            (GeoPoint.create(0.0, 0.0) as DomainResult.Success).value)
        compose.setContent {
            SoundScapeTheme {
                SoundScapeNavHost(homeContent = { navigate ->
                    HomeScreen(
                        viewport.value, {}, navigate, feed = feed.value, layout = currentHomeLayout(),
                        playRecording = played::add,
                    )
                })
            }
        }
        capture("fixture-loading")
        compose.runOnIdle {
            viewport.value = HomeUiState.Content(listOf(city))
            feed.value = HomeFeed(DomainResult.Success(emptyList()), HomeShelf(listOf(playlist)))
        }
        compose.onNodeWithText(text(PresentationR.string.home_recent_empty)).assertIsDisplayed()
        compose.onNodeWithText(playlist.title).assertIsDisplayed()
        compose.onNodeWithText("Под настроение").assertDoesNotExist()
        capture("fixture-empty-history")
        compose.runOnIdle {
            feed.value = feed.value.copy(recent = DomainResult.Success(listOf(HomeRecording(recording.id, recording))))
        }
        compose.onNodeWithText(recording.title).assertIsDisplayed()
        compose.runOnIdle { assertEquals(emptyList<HomeRecording>(), played) }
        capture("fixture-content")
        compose.onNodeWithText(recording.title).performClick()
        compose.runOnIdle {
            assertEquals(listOf(recording.id), played.map { it.id })
            viewport.value = HomeUiState.Content(listOf(city), fromCache = true, refreshError = DomainError.Server)
        }
        compose.onNodeWithTag("home-feed").performScrollToIndex(0)
        compose.onNodeWithText(text(PresentationR.string.home_music_from_cache)).assertIsDisplayed()
        compose.onNodeWithText(recording.title).assertIsDisplayed()
        capture("fixture-error-with-cache")
        compose.runOnIdle {
            viewport.value = HomeUiState.Content(listOf(city), fromCache = true, refreshError = DomainError.Network)
            feed.value = feed.value.copy(offline = true)
        }
        compose.onNodeWithTag("home-feed").performScrollToIndex(0)
        compose.onNodeWithText(text(PresentationR.string.home_no_connection)).assertIsDisplayed()
        compose.onNodeWithText(text(PresentationR.string.home_music_available_offline)).assertIsDisplayed()
        compose.onNodeWithText(text(PresentationR.string.settings_retry)).assertDoesNotExist()
        capture("fixture-offline-with-cache")
        compose.onNodeWithTag("home-feed").performScrollToNode(hasTestTag("home-city-list"))
        compose.onNodeWithTag("home-city-list").performScrollTo()
        compose.onNodeWithText(city.title).assertIsDisplayed()
    }

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("ss01Screenshots") != "true") return
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val directory = requireNotNull(instrumentation.targetContext.getExternalFilesDir("ui-01-ss01"))
        val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        File(directory, "$name.png").outputStream().use { output ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
        }
    }

    private fun scrollTo(value: String) {
        compose.onNodeWithTag("home-feed").performScrollToNode(hasText(value))
    }
}
