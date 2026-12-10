package com.soundscape.app

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeMode
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.ThemeOptions
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.ListeningEvent
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.navigation.HistoryActionsSheet
import com.soundscape.app.navigation.AppBottomBar
import com.soundscape.app.navigation.AppDestination
import com.soundscape.app.navigation.HistoryClearDialog
import com.soundscape.app.navigation.HistoryList
import com.soundscape.app.navigation.HistoryHeader
import com.soundscape.app.navigation.HistoryRow
import com.soundscape.app.navigation.HistorySettingsSheet
import com.soundscape.app.navigation.HistoryState
import java.io.File
import java.time.Instant
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ListeningHistoryScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun offlineHistoryRemainsVisibleAfterRefreshFailure() {
        val page = Page(listOf(row()), false)
        val loaded = HistoryState(LocalAccountScope.Guest, false, DomainResult.Failure(DomainError.Unexpected),
            signIn = null, retained = page)
        compose.setContent {
            HistoryFixture(SoundScapeMode.Dark) {
                HistoryList(loaded, offline = true, actionError = false, position = 0, {}, {}, {})
            }
        }
        compose.onNodeWithText("Нет подключения к интернету").assertIsDisplayed()
        compose.onNodeWithText("Сохранение истории выключено").assertIsDisplayed()
        capture("offline-dark")
        compose.onNodeWithTag("listening-history").performScrollToNode(hasText("Nightcall"))
        compose.onNodeWithText("Nightcall").assertIsDisplayed()
    }

    @Test
    fun entryActionsKeepUnavailableDestinationsDisabled() {
        var deleted = 0
        compose.setContent {
            HistoryFixture {
                HistoryList(content(), false, false, 0, {}, {}, {})
                HistoryActionsSheet(row(), {}, {}, { deleted++ })
            }
        }
        compose.onNodeWithText("Перейти к альбому").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithText("Перейти к исполнителю").assertIsDisplayed().assertIsNotEnabled()
        capture("entry-actions")
        compose.onNodeWithText("Удалить из истории").performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, deleted) }
    }

    @Test
    fun clearingRequiresConfirmationAndCanBeCancelled() {
        val confirming = mutableStateOf(false)
        var cleared = 0
        compose.setContent {
            HistoryFixture {
                HistoryList(content(), false, false, 0, {}, {}, {})
                if (confirming.value) {
                    HistoryClearDialog({ confirming.value = false }) {
                        cleared++
                        confirming.value = false
                    }
                } else {
                    HistorySettingsSheet(true, {}, {}) { confirming.value = true }
                }
            }
        }
        compose.onNodeWithText("Управление историей").assertIsDisplayed()
        if (historyScreenshotsEnabled()) compose.onNodeWithText("Управление историей").captureToImage()
        capture("history-settings")
        compose.onNodeWithText("Очистить историю").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("Очистить всю историю?").assertIsDisplayed()
        capture("clear-confirmation")
        compose.onNodeWithText("Отмена").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(0, cleared) }
        compose.onNodeWithText("Очистить историю").performScrollTo().performClick()
        compose.onNodeWithText("Очистить", substring = false).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, cleared) }
    }

    @Test
    fun longHistoryScrollsPastTheFirstGroup() {
        val rows = List(24) { index ->
            val row = row()
            row.copy(event = row.event.copy(playedAt = Instant.now().minusSeconds(index * 7200L)),
                track = row.track.copy(title = "Композиция ${index + 1}"))
        }
        val page = Page(rows, false)
        val loaded = HistoryState(LocalAccountScope.Guest, true, DomainResult.Success(page),
            signIn = null, retained = page)
        compose.setContent {
            HistoryFixture {
                HistoryList(loaded, offline = false, actionError = false, position = 0, {}, {}, {})
            }
        }
        compose.onNodeWithText("Композиция 1").assertIsDisplayed()
        capture("content-light")
        compose.onNodeWithTag("listening-history").performScrollToNode(hasText("Композиция 24"))
        compose.onNodeWithText("Композиция 24").assertIsDisplayed()
        capture("scrolled-light")
    }

    @Test
    fun emptyHistoryShowsTheCorrectReasonAndCanRetryFailure() {
        val page = Page<HistoryRow>(emptyList(), false)
        val loaded = HistoryState(LocalAccountScope.Guest, true, DomainResult.Success(page),
            signIn = null, retained = page)
        val state = mutableStateOf<HistoryState?>(loaded)
        var retries = 0
        compose.setContent {
            HistoryFixture {
                HistoryList(state.value, false, false, 0, {}, {}, {}, retry = { retries++ })
            }
        }
        compose.onNodeWithText("История пока пуста").assertIsDisplayed()
        compose.runOnIdle { state.value = loaded.copy(enabled = false) }
        compose.onNodeWithText("Сохранение истории выключено").assertIsDisplayed()
        capture("empty-tracking-off")
        compose.runOnIdle { state.value = loaded.copy(cleared = true) }
        compose.onNodeWithText("История очищена").assertIsDisplayed()
        capture("empty-cleared")
        compose.runOnIdle { state.value = loaded.copy(page = DomainResult.Failure(DomainError.Unexpected)) }
        compose.onNodeWithTag("listening-history").performScrollToNode(hasText("Повторить"))
        compose.onNodeWithText("Повторить").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, retries) }
        capture("error-empty")
        if (historyScreenshotsEnabled()) {
            compose.runOnIdle { state.value = loaded }
            compose.onNodeWithTag("listening-history").performScrollToNode(hasText("История пока пуста"))
            compose.onNodeWithText("История пока пуста").assertIsDisplayed()
            capture("empty-first-use")
            compose.runOnIdle { state.value = null }
            capture("initial-loading")
            compose.runOnIdle { state.value = content().copy(loading = true) }
            compose.onNodeWithText("Обновляем историю…").assertIsDisplayed().captureToImage()
            capture("loading-with-data")
        }
    }

    @Composable
    private fun HistoryFixture(mode: SoundScapeMode = SoundScapeMode.Light, content: @Composable () -> Unit) {
        SoundScapeTheme(ThemeOptions(mode = mode)) {
            Column(Modifier.fillMaxSize().background(SoundScapeTheme.colors.background).statusBarsPadding()) {
                HistoryHeader({}, true, {})
                Box(Modifier.weight(1f)) { content() }
                AppBottomBar(AppDestination.Music.route) {}
            }
        }
    }

    private fun content(): HistoryState {
        val page = Page(listOf(row()), false)
        return HistoryState(LocalAccountScope.Guest, true, DomainResult.Success(page), signIn = null, retained = page)
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        captureHistoryScreenshot(name)
    }

    private fun row(): HistoryRow {
        val id = UUID.randomUUID()
        val event = ListeningEvent(UUID.randomUUID(), id, Instant.parse("2026-10-28T14:18:00Z"))
        return HistoryRow(event, PlaybackTrack(id, "Nightcall", "Kavinsky"), TrackAvailability.IN_APP)
    }
}

internal fun captureHistoryScreenshot(name: String) {
    if (!historyScreenshotsEnabled()) return
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    instrumentation.uiAutomation.waitForIdle(500, 5_000)
    val image = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
    File(instrumentation.targetContext.cacheDir, "ss08-$name.png").outputStream().use {
        check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
    }
    image.recycle()
}

private fun historyScreenshotsEnabled() =
    InstrumentationRegistry.getArguments().getString("ss08Screenshots") == "true"
