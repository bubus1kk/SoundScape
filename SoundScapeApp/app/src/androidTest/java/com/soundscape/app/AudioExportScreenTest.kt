package com.soundscape.app

import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.media3.common.util.UnstableApi
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.core.domain.repository.PlaybackSourceResolver
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.navigation.DownloadFeedback
import com.soundscape.app.playback.AudioExport
import com.soundscape.app.playback.DownloadProgress
import com.soundscape.app.playback.PlaybackResources
import dagger.hilt.android.EntryPointAccessors
import java.net.URI
import java.time.Clock
import java.util.UUID
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Only the resolver and session are controlled. No provider traffic or real account changes. */
@OptIn(UnstableApi::class)
class AudioExportScreenTest {
    @get:Rule val compose = createComposeRule()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as SoundScapeApplication
    private val resources = EntryPointAccessors.fromApplication(app, PlaybackResources::class.java)

    @Test
    fun checkingIsCancellableAndOtherSessionsNeverInheritTheTransfer() {
        val track = UUID.randomUUID()
        val session = UUID.randomUUID()
        val profile = object : ProfileSession by app.profile {
            override val signInIdentity = MutableStateFlow<UUID?>(session)
            override val accountId = MutableStateFlow<UUID?>(session)
        }
        var attempts = 0
        val resolver = object : PlaybackSourceResolver {
            override suspend fun resolve(trackId: UUID): DomainResult<PlaybackSource> {
                attempts++
                if (attempts == 2) return DomainResult.Success(
                    PlaybackSource.InApp(trackId, URI("https://example.test/stream"), cacheAllowed = true),
                )
                awaitCancellation()
            }
        }
        val export = compose.runOnIdle {
            AudioExport(resources.audioDownloads(), resolver, resources.audioCache(), profile, Clock.systemUTC())
        }
        compose.setContent {
            SoundScapeTheme {
                Column { DownloadFeedback(export.state.collectAsState().value.progress, export::cancel) }
            }
        }
        compose.runOnIdle { export.start(track, session, false) }
        compose.onNodeWithText(app.getString(R.string.offline_download_denied)).assertIsDisplayed()
        compose.runOnIdle {
            export.start(track, session, true)
            export.start(track, session, true)
        }
        compose.onNodeWithText(app.getString(R.string.offline_download_checking)).assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.offline_download_cancel)).performClick()
        compose.onNodeWithText(app.getString(R.string.offline_download_cancelled)).assertIsDisplayed()
        compose.runOnIdle { export.start(track, session, true) }
        compose.onNodeWithText(app.getString(R.string.offline_download_unavailable)).assertIsDisplayed()
        compose.runOnIdle {
            export.start(track, session, true)
            profile.signInIdentity.value = UUID.randomUUID()
        }
        compose.waitUntil(5_000) { export.state.value.progress == DownloadProgress.Idle }
        compose.runOnIdle { export.start(track, session, true) }
        assertEquals(3, attempts)
        assertEquals(null, export.state.value.track)
    }
}
