package com.soundscape.app

import android.graphics.Bitmap
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.runtime.mutableStateOf
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.PlaylistSummary
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.presentation.home.HomeLayout
import com.soundscape.app.presentation.library.LibraryActions
import com.soundscape.app.presentation.library.LibraryItem
import com.soundscape.app.presentation.library.LibraryOwner
import com.soundscape.app.presentation.library.LibraryPage
import com.soundscape.app.presentation.library.LibraryScreen
import com.soundscape.app.presentation.library.LibrarySource
import com.soundscape.app.presentation.library.LibraryState
import java.io.File
import java.util.UUID
import kotlin.time.Duration.Companion.minutes
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun guestCanEnterExistingSignInWithoutSeeingCollections() {
        var signIns = 0
        show(LibraryState(), actions(signIn = { signIns++ }))
        compose.onNodeWithText("Сохраняй любимую музыку").assertIsDisplayed()
        compose.onNodeWithText("Плейлисты").assertDoesNotExist()
        capture("fixture-guest")
        compose.onNodeWithText("Войти или зарегистрироваться").performClick()
        compose.runOnIdle { assertEquals(1, signIns) }
    }

    @Test fun savedPlaylistOpensWithoutPlaybackWhileOwnEditIsUnavailable() {
        val owner = LibraryOwner(UUID.randomUUID(), UUID.randomUUID())
        val own = playlist("Мой список", owner.account, false)
        val saved = playlist("Ссылка", UUID.randomUUID(), true)
        val content = LibraryState(owner, mapOf(
            LibrarySource.Own to LibraryPage(items = listOf(own), loading = false),
            LibrarySource.Saved to LibraryPage(items = listOf(saved), loading = false),
            LibrarySource.Favorites to LibraryPage(loading = false),
            LibrarySource.Journeys to LibraryPage(loading = false),
        ))
        val opened = mutableListOf<UUID>()
        var plays = 0
        show(content, actions(open = { opened += it.id }, play = { plays++ }))
        compose.onNodeWithText(saved.title).performClick()
        compose.onNodeWithContentDescription("Действия для «Мой список»").performClick()
        compose.onNodeWithText("Редактировать").assertIsNotEnabled()
        compose.onNodeWithText("Удалить").assertIsNotEnabled()
        compose.runOnIdle {
            assertEquals(listOf(saved.id), opened)
            assertEquals(0, plays)
        }
    }

    @Test fun gridAndOfflineKeepContentVisibleAndLoadingIsDistinctFromEmpty() {
        val owner = LibraryOwner(UUID.randomUUID(), UUID.randomUUID())
        val first = playlist("Первый плейлист", owner.account, false)
        val second = playlist("Сохранённая подборка", UUID.randomUUID(), true)
        val state = mutableStateOf(LibraryState(owner))
        val offline = mutableStateOf(false)
        compose.setContent {
            SoundScapeTheme {
                Surface(Modifier.safeDrawingPadding()) {
                    LibraryScreen(state.value, HomeLayout.Portrait, offline.value, actions(), { _, _ -> },
                        playbackAvailable = true)
                }
            }
        }
        compose.onNodeWithText("Твоя медиатека пока пуста").assertDoesNotExist()
        capture("fixture-loading")
        compose.runOnIdle {
            val pages = LibrarySource.entries.associateWith { LibraryPage(nextOffset = null, loading = false) }
            state.value = LibraryState(owner, pages + mapOf(
                LibrarySource.Own to pages.getValue(LibrarySource.Own).copy(items = listOf(first)),
                LibrarySource.Saved to pages.getValue(LibrarySource.Saved).copy(items = listOf(second)),
            ))
        }
        compose.onNodeWithText(first.title).assertIsDisplayed()
        capture("fixture-list")
        compose.onNodeWithContentDescription("Сетка").performClick()
        compose.onNodeWithText(second.title).assertIsDisplayed()
        capture("fixture-grid")
        compose.onNodeWithContentDescription("Список").performClick()
        compose.runOnIdle { offline.value = true }
        compose.onNodeWithText("Нет подключения к интернету").assertIsDisplayed()
        compose.onNodeWithText(first.title).assertIsDisplayed()
        capture("fixture-offline")
        compose.runOnIdle {
            offline.value = false
            state.value = state.value.copy(collections = LibrarySource.entries.associateWith {
                LibraryPage(nextOffset = null, loading = false, error = DomainError.Server)
            })
        }
        compose.onNodeWithText("Не удалось загрузить медиатеку").assertIsDisplayed()
        capture("fixture-error")
    }

    @Test fun wideLibraryOpensFavoritesAndPlaysOnlyOnExplicitAction() {
        val owner = LibraryOwner(UUID.randomUUID(), UUID.randomUUID())
        val track = Track(UUID.randomUUID(), "Трек из избранного", "Исполнитель", 3.minutes, TrackAvailability.IN_APP)
        val playlist = playlist("Тестовая подборка", owner.account, false)
        val pages = LibrarySource.entries.associateWith { LibraryPage(nextOffset = null, loading = false) }
        val state = LibraryState(owner, pages + mapOf(
            LibrarySource.Own to pages.getValue(LibrarySource.Own).copy(items = listOf(playlist)),
            LibrarySource.Favorites to pages.getValue(LibrarySource.Favorites).copy(items = listOf(LibraryItem.Favorite(track))),
        ))
        val layout = if (InstrumentationRegistry.getArguments().getString("ss02Layout") == "Tablet") {
            HomeLayout.Tablet
        } else HomeLayout.Landscape
        if (layout == HomeLayout.Landscape) {
            compose.activityRule.scenario.onActivity {
                it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            }
            compose.waitUntil(5_000) {
                compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            }
        }
        val played = mutableListOf<UUID>()
        show(state, actions(play = { played += it.id }), layout)

        val feed = compose.onNodeWithTag("library-feed")
        feed.performScrollToNode(hasText("Избранные треки"))
        compose.onNodeWithText("Избранные треки").assertIsDisplayed()
        capture("fixture-" + layout.name.lowercase())
        compose.onNodeWithText("Избранные треки").performClick()
        feed.performScrollToNode(hasText(track.title))
        compose.onNodeWithText(track.title).assertIsDisplayed()
        artists.check(track.artist, track.id)
        compose.runOnIdle { assertEquals(emptyList<UUID>(), played) }
        compose.onNodeWithContentDescription("Воспроизвести «${track.title}»").performClick()
        compose.runOnIdle { assertEquals(listOf(track.id), played) }
    }

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("ss02Screenshots") != "true") return
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val directory = requireNotNull(instrumentation.targetContext.getExternalFilesDir("ui-ss02"))
        val bitmap = compose.onNodeWithTag("library-screen").captureToImage().asAndroidBitmap()
        File(directory, "$name.png").outputStream().use { output ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
        }
    }

    private val artists = ArtistTapProbe(compose)

    private fun show(state: LibraryState, actions: LibraryActions, layout: HomeLayout = HomeLayout.Portrait) {
        artists.setContent {
            SoundScapeTheme {
                Surface(Modifier.safeDrawingPadding()) {
                    LibraryScreen(state, layout, false, actions, { _, _ -> }, playbackAvailable = true)
                }
            }
        }
    }

    private fun actions(
        signIn: () -> Unit = {},
        open: (LibraryItem.Playlist) -> Unit = {},
        play: (LibraryItem) -> Unit = {},
    ) = LibraryActions({}, {}, signIn, {}, {}, play, open, { _, _ -> })

    private fun playlist(title: String, owner: UUID, saved: Boolean) = LibraryItem.Playlist(
        PlaylistSummary(UUID.randomUUID(), owner, title, Visibility.PUBLIC, 1, false), saved,
    )
}
