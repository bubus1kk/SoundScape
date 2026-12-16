package com.soundscape.app

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeMode
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.ThemeOptions
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.model.Playlist
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.PlaylistItem
import com.soundscape.app.core.domain.model.PlaylistSummary
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.model.UserProfile
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.repository.ContentScope
import com.soundscape.app.core.domain.repository.PlaylistLibrary
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.navigation.PlayerPlaylistSheet
import com.soundscape.app.navigation.PlayerPlaylistViewModel
import com.soundscape.app.navigation.currentHomeLayout
import com.soundscape.app.presentation.playlist.PlaylistViewer
import com.soundscape.app.presentation.playlist.PlaylistViewerActions
import com.soundscape.app.presentation.playlist.PlaylistViewerContent
import com.soundscape.app.presentation.playlist.PlaylistViewerControls
import com.soundscape.app.presentation.playlist.PlaylistViewerState
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class PlayerPlaylistTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val store = TestLibrary()
    private val model = PlayerPlaylistViewModel(store, store, store)
    private val song = PlaybackTrack(UUID.randomUUID(), "Новый трек", "Группа")

    @Test
    fun rotatingWhileCreatingPreservesTitleTrackAndConfirmation() {
        compose.runOnIdle { model.open(song) }
        mountPicker()
        compose.onNodeWithText("Создать плейлист").assertDoesNotExist()
        click("В дорогу")
        compose.runOnIdle { assertTrue(model.state.value!!.membership[store.saved.id] == true) }
        rotate(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, Configuration.ORIENTATION_LANDSCAPE)
        compose.onNodeWithText("Новый трек").assertIsDisplayed()
        compose.onNodeWithText("В дорогу").assertIsDisplayed()
        compose.runOnIdle { assertTrue(model.state.value!!.membership[store.saved.id] == true) }
        capture("landscape")
        rotate(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, Configuration.ORIENTATION_PORTRAIT)
        compose.onNodeWithText("В дорогу").assertIsDisplayed()
        capture("portrait")
        assertEquals(1, store.writes.size)
        assertEquals(listOf(store.first, song.id), store.saved.items.map { it.track.id })
    }

    private fun rotate(request: Int, orientation: Int) {
        compose.activityRule.scenario.onActivity { it.requestedOrientation = request }
        compose.waitUntil(15_000) { compose.activity.resources.configuration.orientation == orientation }
        mountPicker()
    }

    private fun mountPicker() {
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                val picker by model.state.collectAsState()
                SoundScapeTheme { picker?.let { PlayerPlaylistSheet(it, model, false, {}) {} } }
            }
        }
    }

    private fun capture(name: String) {
        val label = InstrumentationRegistry.getArguments().getString("ss05ScreenshotLabel") ?: return
        compose.waitForIdle()
        val image = checkNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
        val directory = checkNotNull(compose.activity.getExternalFilesDir("ui-ss05"))
        directory.resolve("picker-$name-$label.png").outputStream().use {
            check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    @Test
    fun appendAndReopenInViewer() {
        show()
        compose.onNodeWithText("Чужой").assertDoesNotExist()
        compose.onNodeWithText("Редакция").assertDoesNotExist()
        click("В дорогу")
        compose.runOnIdle {
            assertTrue(model.state.value!!.membership[store.saved.id] == true)
            model.open(song)
        }
        compose.runOnIdle { assertTrue(model.state.value!!.membership[store.saved.id] == true) }
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContent {
            SoundScapeTheme {
                PlaylistViewer(PlaylistViewerState(PlaylistViewerContent(store.saved), loading = false),
                    currentHomeLayout(), false, "", PlaylistViewerControls(playback = true), emptyMap(),
                    PlaylistViewerActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})) {}
            }
        }
        }
        compose.onNodeWithTag("playlist-viewer-list").performScrollToNode(hasText("Новый трек"))
        compose.onNodeWithText("Новый трек").performScrollTo().assertIsDisplayed()
        assertEquals(3, store.reads)
        assertEquals(1L, store.writes.single().expectedRevision)
        assertEquals(listOf(store.first, song.id), store.saved.items.map { it.track.id })
        assertEquals("Описание", store.saved.description)
    }

    @Test
    fun conflictReadsConcurrentChangesAndRejectsDuplicate() {
        store.failure = DomainError.VersionConflict
        show()
        click("В дорогу")
        compose.onNodeWithText(compose.activity.getString(R.string.player_playlist_conflict)).assertIsDisplayed()
        val concurrent = item(UUID.randomUUID(), "Ещё один")
        store.saved = store.saved.copy(items = store.saved.items + concurrent, revision = 2)
        click("В дорогу")
        compose.runOnIdle { model.open(song) }
        click("В дорогу")
        compose.runOnIdle { assertFalse(model.state.value!!.membership[store.saved.id] == true) }
        assertEquals(listOf(1L, 2L, 3L), store.writes.map { it.expectedRevision })
        assertEquals(listOf(store.first, concurrent.track.id), store.saved.items.map { it.track.id })
    }

    @Test
    fun privateCreateRetriesIdenticalMutationAfterTimeout() {
        store.failure = DomainError.Timeout
        show(SoundScapeMode.Dark)
        compose.onNodeWithText("Создать плейлист").assertDoesNotExist()
        click("В дорогу")
        compose.runOnIdle { assertFalse(model.state.value!!.membership[store.saved.id] == true) }
        compose.onNodeWithText("Открыть плейлист").assertDoesNotExist()
        click("Повторить")
        compose.runOnIdle { assertTrue(model.state.value!!.membership[store.saved.id] == true) }
        assertEquals(2, store.writes.size)
        assertEquals(store.writes.first(), store.writes.last())
        assertEquals(1L, store.writes.first().expectedRevision)
        assertEquals(Visibility.PUBLIC, store.saved.visibility)
        assertEquals(listOf(store.first, song.id), store.saved.items.map { it.track.id })
    }

    @Test
    fun rejectsFullOrTransferredPlaylistAndClearsOnLogout() {
        store.saved = store.saved.copy(items = List(100) { item(store.first, "Трек") })
        show()
        click("В дорогу")
        compose.onNodeWithText("В плейлисте уже 100 треков").assertIsDisplayed()
        store.saved = store.saved.copy(ownerId = UUID.randomUUID())
        click("В дорогу")
        compose.onNodeWithText("Плейлист больше недоступен для изменения").assertIsDisplayed()
        compose.runOnIdle { store.accountId.value = null }
        compose.runOnIdle { assertNull(model.state.value) }
        assertEquals(0, store.writes.size)
    }

    private fun click(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()

    private fun show(mode: SoundScapeMode = SoundScapeMode.Light) {
        var opened by mutableStateOf<Playlist?>(null)
        compose.runOnIdle { model.open(song) }
        compose.setContent {
            val state by model.state.collectAsState()
            val scope = rememberCoroutineScope()
            SoundScapeTheme(ThemeOptions(mode = mode)) {
                state?.let {
                    PlayerPlaylistSheet(it, model, false, {}) { id ->
                        scope.launch { opened = store.get(id).value }
                    }
                }
                opened?.let {
                    PlaylistViewer(PlaylistViewerState(PlaylistViewerContent(it), loading = false),
                        currentHomeLayout(), false, "", PlaylistViewerControls(playback = true), emptyMap(),
                        PlaylistViewerActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})) {}
                }
            }
        }
    }
}

private fun item(id: UUID, title: String) =
    PlaylistItem(Track(id, title, "Группа", 60.seconds, TrackAvailability.IN_APP))

private class TestLibrary : PlaylistLibrary, ProfileSession {
    private val owner = UUID.randomUUID()
    override val accountId = MutableStateFlow<UUID?>(owner)
    val first = UUID.randomUUID()
    var saved = Playlist(UUID.randomUUID(), owner, "В дорогу", Visibility.PUBLIC,
        listOf(item(first, "Первая")), 1, "Описание")
    var failure: DomainError? = null
    var empty = false
    var reads = 0
    val writes = mutableListOf<MutationIdentity>()

    override suspend fun list(scope: ContentScope, page: PageRequest): DomainResult<Page<PlaylistSummary>> {
        check(scope == ContentScope.MINE)
        val mine = PlaylistSummary(saved.id, owner, saved.title, saved.visibility, saved.revision, false)
        val rows = listOf(mine.copy(title = "Чужой", ownerId = UUID.randomUUID()),
            mine.copy(title = "Редакция", isEditorial = true), mine)
        return DomainResult.Success(Page(if (empty) emptyList() else rows, false))
    }

    override suspend fun get(id: UUID): DomainResult.Success<Playlist> {
        check(id == saved.id)
        reads++
        return DomainResult.Success(saved)
    }

    override suspend fun save(mutation: MutationIdentity, input: PlaylistInput): DomainResult<Playlist> {
        writes += mutation
        failure?.let { failure = null; return DomainResult.Failure(it) }
        saved = Playlist(mutation.objectId, owner, input.title, input.visibility,
            input.trackIds.map { item(it, if (it == first) "Первая" else "Новый трек") },
            (mutation.expectedRevision ?: 0L) + 1, input.description)
        return DomainResult.Success(saved)
    }

    override suspend fun delete(mutation: MutationIdentity) = error("delete")
    override suspend fun create(id: UUID, input: PlaylistInput) = error("create")
    override suspend fun update(id: UUID, expectedRevision: Long, input: PlaylistInput) = error("update")
    override suspend fun currentUser(): DomainResult<UserProfile?> = DomainResult.Success(null)
    override suspend fun restore() = Unit
    override suspend fun signIn(email: String, password: String) = error("signIn")
    override suspend fun signOut() = Unit
}
