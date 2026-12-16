package com.soundscape.app

import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.core.domain.model.PlaybackStatus
import com.soundscape.app.core.domain.repository.PlaybackSourceResolver
import com.soundscape.app.device.DiscoveryPlayback
import com.soundscape.app.playback.Media3PlaybackEngine
import com.soundscape.app.playback.PlaybackCoordinator
import com.soundscape.app.playback.PlaybackPersistence
import com.soundscape.app.playback.PlaybackSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeMode
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.ThemeOptions
import com.soundscape.app.core.domain.model.DiaryEntry
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.presentation.diary.DiaryEntryScreen
import com.soundscape.app.presentation.diary.EntryActions
import com.soundscape.app.presentation.diary.EntryDeletion
import com.soundscape.app.presentation.diary.EntryProblem
import com.soundscape.app.presentation.diary.EntryUi
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlin.time.Duration.Companion.minutes
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DiaryEntryScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val artists = ArtistTapProbe(compose)
    private val first = Track(UUID.randomUUID(), "Midnight City", "M83", 4.minutes, TrackAvailability.IN_APP)
    private val second = first.copy(id = UUID.randomUUID(), title = "Nightcall", artist = "Kavinsky",
        availability = TrackAvailability.EXTERNAL_ONLY)
    private val entry = DiaryEntry(UUID.randomUUID(), UUID.randomUUID(), "Ночной Париж", LocalDate.of(2026, 10, 14),
        listOf(first.id, second.id), emptyList(), 1, locationName = "Париж, Франция", body = "Вечерние огни у реки.")
    private val ui = mutableStateOf(EntryUi(entry, editable = true))
    private var deleted = 0
    private val played = mutableListOf<Track>()

    @Test fun noAutoplayAndExplicitMusicActions() {
        show()
        compose.onNodeWithText("14 октября 2026").assertIsDisplayed()
        compose.onNodeWithText("Открыть галерею").assertDoesNotExist()
        capture("content")
        assertEquals(emptyList<Track>(), played)
        compose.onNodeWithText("Nightcall").performScrollTo()
        artists.check(first.artist, first.id, scroll = true)
        compose.onNodeWithContentDescription(compose.activity.getString(
            com.soundscape.app.presentation.R.string.map_play)).performClick()
        compose.onNodeWithContentDescription(compose.activity.getString(
            com.soundscape.app.presentation.R.string.map_external)).performClick()
        assertEquals(listOf(first, second), played)
        ui.value = ui.value.copy(playing = first.id)
        compose.onNodeWithContentDescription("Пауза").performScrollTo()
        capture("playing")
    }

    @Test fun galleryBoundariesAndLongText() {
        ui.value = EntryUi(entry.copy(photos = List(10) { MediaReference("test-$it") },
            title = "Ночная прогулка вдоль Сены и воспоминания о Париже", body = "Вечерние огни у реки. ".repeat(40)))
        show(SoundScapeMode.Dark)
        capture("long-dark")
        compose.onNodeWithText("Открыть галерею").performScrollTo().performClick()
        compose.onNodeWithText("1 из 10").assertIsDisplayed()
        repeat(9) { compose.onNodeWithText("Следующее").performClick() }
        compose.onNodeWithText("10 из 10").assertIsDisplayed()
        compose.onNodeWithText("Фото 10").assertIsDisplayed()
        capture("gallery-dark")
        compose.onNodeWithText("Предыдущее").performClick()
        compose.onNodeWithText("9 из 10").assertIsDisplayed()
    }

    @Test fun cancelThenConfirmAndRetry() {
        show()
        compose.onNodeWithContentDescription("Действия").performClick()
        compose.onNodeWithText("Удалить запись").performClick()
        compose.onNodeWithText("Отмена").assertIsDisplayed()
        capture("confirm", "Удалить запись?")
        compose.onNodeWithText("Отмена").performClick()
        assertEquals(0, deleted)
        compose.onNodeWithContentDescription("Действия").performClick()
        compose.onNodeWithText("Удалить запись").performClick()
        compose.onNodeWithText("Удалить запись").performClick()
        assertEquals(1, deleted)
        ui.value = ui.value.copy(deletion = EntryDeletion.Failed)
        compose.onNodeWithText("Повторить").performClick()
        assertEquals(2, deleted)
    }

    @Test fun offlineEditTargetsCurrentIdAndDeleteIsDisabled() {
        show(offline = true)
        compose.onNodeWithContentDescription("Действия").performClick()
        compose.onNodeWithText("Удалить запись").assertIsNotEnabled()
        compose.onNodeWithText("Редактировать запись").performClick()
        compose.runOnIdle { assertEquals(entry.id, edited) }
    }

    @Test fun missingAndRetry() {
        ui.value = EntryUi(problem = EntryProblem.Missing)
        show()
        compose.onNodeWithText("Запись недоступна").assertIsDisplayed()
        capture("missing")
        ui.value = EntryUi(problem = EntryProblem.Failed)
        compose.onNodeWithText("Повторить").performClick()
        compose.onNodeWithText("Ночной Париж").assertIsDisplayed()
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Test fun explicitTrackClickDecodesLocalAudioThroughDiscoveryPlayback() {
        val audio = File.createTempFile("ss17-", ".wav", compose.activity.cacheDir)
        val scope = MainScope()
        val account = MediaSessionQueueTest.Guest()
        val resolver = object : PlaybackSourceResolver {
            override suspend fun resolve(trackId: UUID): DomainResult<PlaybackSource> =
                DomainResult.Success(PlaybackSource.InApp(trackId, audio.toURI()))
        }
        val store = object : PlaybackPersistence {
            override fun read(): PlaybackSnapshot? = null
            override fun write(snapshot: PlaybackSnapshot?) = Unit
        }
        val player = PlaybackCoordinator(resolver, account, store, { false }, scope, Dispatchers.IO)
        val action = DiscoveryPlayback(player, resolver, account)
        val exo = compose.runOnIdle { ExoPlayer.Builder(compose.activity).build() }
        val engine = Media3PlaybackEngine(exo)
        try {
            writePcmFixture(audio)
            compose.runOnIdle {
                player.attach(engine)
                exo.addListener(engine)
                exo.addListener(object : Player.Listener {
                    override fun onEvents(playerView: Player, events: Player.Events) = player.onEngineEvent()
                })
            }
            ui.value = EntryUi(entry.copy(trackIds = listOf(first.id), body = null))
            show { track -> action.play(track) { error("Unexpected external navigation") } }
            compose.onNodeWithText(first.title).assertIsDisplayed()
            assertEquals(null, player.state.value.queue.current)
            compose.onNodeWithContentDescription(compose.activity.getString(
                com.soundscape.app.presentation.R.string.map_play)).performClick()
            compose.waitUntil(30_000) {
                val state = player.state.value
                state.status == PlaybackStatus.PLAYING && compose.runOnUiThread { exo.currentPosition > 100 }
            }
            assertEquals(first.id, player.state.value.queue.current?.trackId)
        } finally {
            compose.runOnIdle {
                player.detach(engine)
                scope.cancel()
                exo.release()
            }
            audio.delete()
        }
    }

    private var edited: UUID? = null

    private fun show(mode: SoundScapeMode = SoundScapeMode.Light, offline: Boolean = false,
        play: (Track) -> Unit = { played.add(it) }) {
        artists.setContent {
            SoundScapeTheme(ThemeOptions(mode = mode)) {
                Surface(Modifier.safeDrawingPadding()) {
                    DiaryEntryScreen(ui.value, EntryActions({}, { ui.value = EntryUi(entry) }, {}, { edited = it.entryId },
                        { deleted++ }, {}, play), "", offline,
                        photo = { index, modifier, _ ->
                            Box(modifier, contentAlignment = Alignment.Center) { Text("Фото ${index + 1}") }
                        }, track = { if (it == first.id) first else second })
                }
            }
        }
    }

    private fun capture(name: String, dialog: String? = null) {
        val root = if (dialog == null) compose.onRoot() else compose.onNodeWithText(dialog).onParent()
        val bitmap = root.captureToImage().asAndroidBitmap()
        File(compose.activity.getExternalFilesDir(null), "SS17-$name.png").outputStream().use {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
