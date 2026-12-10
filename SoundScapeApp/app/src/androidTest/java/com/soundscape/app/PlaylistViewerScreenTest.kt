package com.soundscape.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeMode
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.ThemeOptions
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.navigation.AppBottomBar
import com.soundscape.app.navigation.AppDestination
import com.soundscape.app.presentation.home.HomeLayout
import com.soundscape.app.presentation.playlist.PlaylistOccurrence
import com.soundscape.app.presentation.playlist.PlaylistViewer
import com.soundscape.app.presentation.playlist.PlaylistViewerActions
import com.soundscape.app.presentation.playlist.PlaylistViewerContent
import com.soundscape.app.presentation.playlist.PlaylistViewerControls
import com.soundscape.app.presentation.playlist.PlaylistViewerState
import java.io.File
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PlaylistViewerScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun localSearchPreservesDuplicatesAndGlobalPlayReceivesExplicitActionsOnly() {
        val selected = mutableListOf<Int>()
        var plays = 0
        var shuffles = 0
        show(PlaylistViewerState(content = fixture, loading = false),
            actions = actions(play = { plays++ }, shuffle = { shuffles++ }, track = { selected += it.position }))
        compose.onNodeWithText(fixture.title).assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, plays + shuffles + selected.size) }
        capture("content")
        compose.onNode(hasSetTextAction()).performTextReplacement("no match")
        scrollTo("Треки не найдены")
        compose.onNodeWithText("Треки не найдены").assertIsDisplayed()
        capture("no-results")
        compose.onNodeWithContentDescription("Воспроизвести").performClick()
        compose.onNodeWithContentDescription("Перемешать").performClick()
        compose.onNodeWithText("Очистить запрос").performClick()
        scrollTo("Второй трек")
        compose.onNodeWithText("Второй трек").assertIsDisplayed()
        compose.onNodeWithText("Второй трек").performClick()
        compose.runOnIdle {
            assertEquals(1, plays)
            assertEquals(1, shuffles)
            assertEquals(listOf(1), selected)
        }
        compose.onNodeWithTag("playlist-viewer-list").performScrollToNode(hasSetTextAction())
        compose.onNode(hasSetTextAction()).performTextReplacement("ПОВТОР")
        scrollTo("Повтор")
        compose.onAllNodesWithText("Повтор").assertCountEquals(2)
    }

    @Test
    fun loadingErrorOfflineDeniedAndEmptyAreDifferentAndRetryIsExplicit() {
        val state = mutableStateOf(PlaylistViewerState())
        val offline = mutableStateOf(false)
        var retry = 0
        var back = 0
        show({ state.value }, { offline.value }, actions(retry = { retry++ }, back = { back++ }))
        compose.onNodeWithText("Композиции").assertIsDisplayed()
        capture("loading")
        compose.runOnIdle { state.value = PlaylistViewerState(loading = false, failure = DomainError.Server) }
        compose.onNodeWithText("Не удалось загрузить плейлист").assertIsDisplayed()
        capture("error")
        compose.onNodeWithText("Повторить").performClick()
        compose.runOnIdle {
            assertEquals(1, retry)
            state.value = PlaylistViewerState(fixture)
        }
        compose.onNodeWithText("Обновляем плейлист…").assertIsDisplayed()
        compose.onNodeWithText(fixture.title).assertIsDisplayed()
        capture("loading-retained")
        compose.runOnIdle {
            state.value = PlaylistViewerState(fixture, loading = false, failure = DomainError.Network)
            offline.value = true
        }
        compose.onNodeWithText("Нет подключения к интернету").assertIsDisplayed()
        compose.onNodeWithText(fixture.title).assertIsDisplayed()
        capture("offline-retained")
        compose.runOnIdle {
            offline.value = false
            state.value = PlaylistViewerState(loading = false, failure = DomainError.NotFound)
        }
        compose.onNodeWithText("Плейлист недоступен").assertIsDisplayed()
        compose.onNodeWithText(fixture.title).assertDoesNotExist()
        capture("unavailable")
        compose.onNodeWithText("Назад").performClick()
        compose.runOnIdle {
            assertEquals(1, back)
            state.value = PlaylistViewerState(fixture.copy(occurrences = emptyList()), loading = false)
        }
        scrollTo("В плейлисте пока нет треков")
        compose.onNodeWithText("В плейлисте пока нет треков").assertIsDisplayed()
        capture("empty")
    }

    @Test
    fun externalTrackIsExplicitAndCanNeverBeAddedToInAppQueue() {
        val external = fixture.occurrences.first().copy(availability = TrackAvailability.EXTERNAL_ONLY)
        val opened = mutableListOf<UUID>()
        val played = mutableListOf<UUID>()
        show(PlaylistViewerState(fixture.copy(occurrences = listOf(external)), loading = false),
            actions = actions(track = { played += it.id }, external = { opened += it.id }))
        scrollTo("Треки этого плейлиста доступны только во внешних сервисах.")
        compose.onNodeWithContentDescription("Воспроизвести").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Перемешать").assertIsNotEnabled()
        capture("external-only")
        val openSource = "Открыть внешний источник"
        compose.onNodeWithTag("playlist-viewer-list").performScrollToNode(hasContentDescription(openSource))
        compose.onNodeWithContentDescription(openSource).assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Действия с треком «Повтор»").performClick()
        compose.onNodeWithText("Воспроизвести следующим").assertIsNotEnabled()
        compose.onNodeWithText("Добавить в очередь").assertIsNotEnabled()
        compose.runOnIdle {
            assertEquals(listOf(external.id), opened)
            assertEquals(emptyList<UUID>(), played)
        }
    }

    @Test
    fun wideLayoutsKeepLocalSearchAndSelectOccurrenceWithoutAutoplay() {
        val layout = if (InstrumentationRegistry.getArguments().getString("ss03Layout") == "Tablet") {
            HomeLayout.Tablet
        } else HomeLayout.Landscape
        val selected = mutableListOf<Int>()
        show({ PlaylistViewerState(fixture, loading = false) }, { false },
            actions(track = { selected += it.position }), layout)
        compose.onNodeWithText(fixture.title).assertIsDisplayed()
        compose.runOnIdle { assertEquals(emptyList<Int>(), selected) }
        capture(layout.name.lowercase())
        compose.onNode(hasSetTextAction()).performTextReplacement("Второй")
        compose.onNodeWithText("Второй трек").performClick()
        compose.runOnIdle { assertEquals(listOf(1), selected) }
    }

    private fun scrollTo(value: String) {
        compose.onNodeWithTag("playlist-viewer-list").performScrollToNode(hasText(value))
    }

    private fun show(state: PlaylistViewerState, actions: PlaylistViewerActions) = show({ state }, { false }, actions)

    private fun show(
        state: () -> PlaylistViewerState,
        offline: () -> Boolean,
        actions: PlaylistViewerActions,
        layout: HomeLayout = HomeLayout.Portrait,
    ) {
        val mode = if (InstrumentationRegistry.getArguments().getString("ss03Dark") == "true") {
            SoundScapeMode.Dark
        } else SoundScapeMode.Light
        compose.setContent {
            var query by remember { mutableStateOf("") }
            val artwork = remember { BitmapFactory.decodeFile(File(artifacts(), "cover-reference.png").path)?.asImageBitmap() }
            SoundScapeTheme(ThemeOptions(mode = mode)) {
                Column(Modifier.fillMaxSize().statusBarsPadding()) {
                    Column(Modifier.weight(1f)) {
                        PlaylistViewer(state(), layout, offline(), query, PlaylistViewerControls(playback = true),
                            emptyMap(), actions.copy(query = { query = it })) { modifier ->
                            artwork?.let { Image(it, null, modifier, contentScale = ContentScale.Crop) }
                        }
                    }
                    if (layout == HomeLayout.Portrait) AppBottomBar(AppDestination.Music.route) {}
                }
            }
        }
    }

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("ss03Screenshots") != "true") return
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        File(artifacts(), "$name.png").outputStream().use { output ->
            check(image.compress(Bitmap.CompressFormat.PNG, 100, output))
        }
    }

    private fun artifacts() = requireNotNull(
        InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir("ui-ss03"),
    )

    private fun actions(
        play: () -> Unit = {}, shuffle: () -> Unit = {}, retry: () -> Unit = {}, back: () -> Unit = {},
        track: (PlaylistOccurrence) -> Unit = {}, external: (PlaylistOccurrence) -> Unit = {},
    ) = PlaylistViewerActions(back, retry, {}, play, shuffle, track, external, {}, {}, {}, {}, {}, {}, {})

    private val sharedTrack = UUID(0, 7)
    private val fixture = PlaylistViewerContent(
        UUID(0, 1), UUID(0, 2), "Ночной маршрут", "Ночные огни, синтезаторы и музыка для дороги.",
        Visibility.PUBLIC, true, 1L, listOf(
            PlaylistOccurrence(0, sharedTrack, "Повтор", "Первый исполнитель", TrackAvailability.IN_APP),
            PlaylistOccurrence(1, UUID(0, 8), "Второй трек", "Второй исполнитель", TrackAvailability.IN_APP),
            PlaylistOccurrence(2, sharedTrack, "Повтор", "Первый исполнитель", TrackAvailability.IN_APP),
        ),
    )
}
