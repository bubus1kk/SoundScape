package com.soundscape.app

import android.os.Bundle
import android.content.Intent
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.soundscape.app.device.DeviceZones
import com.soundscape.app.device.PLACE_EVENT_ACTION
import com.soundscape.app.device.PLACE_EVENT_ID
import com.soundscape.app.device.PLACE_EVENT_KIND
import com.soundscape.app.core.domain.model.MapPlaceKind
import java.util.UUID
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.luminance
import androidx.core.view.WindowCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.navigation.SoundScapeNavHost
import com.soundscape.app.navigation.PlaylistLinkRequest
import com.soundscape.app.navigation.PlaylistLinkStore
import com.soundscape.app.navigation.parsePlaylistLink
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import coil3.ImageLoader
import com.soundscape.app.media.ProvideTrackArtwork
import com.soundscape.app.media.TrackArtworkViewModel
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.network.ConnectivityChecker
import com.soundscape.app.media.EditorialMediaImages
import com.soundscape.app.device.AndroidHaptics
import com.soundscape.app.playback.PlaybackConnection
import com.soundscape.app.playback.PlaybackCoordinator
import com.soundscape.app.presentation.settings.SettingsViewModel
import com.soundscape.app.presentation.haptics.LocalHapticFeedbackController
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private const val LIGHT_BACKGROUND_THRESHOLD = 0.5f

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject @EditorialMediaImages lateinit var imageLoader: ImageLoader
    @Inject lateinit var profileSession: ProfileSession
    @Inject lateinit var connectivity: ConnectivityChecker
    @Inject internal lateinit var playbackConnection: PlaybackConnection
    @Inject internal lateinit var playbackCoordinator: PlaybackCoordinator
    @Inject internal lateinit var deviceZones: DeviceZones
    @Inject internal lateinit var haptics: AndroidHaptics
    @Inject internal lateinit var playlistLinks: PlaylistLinkStore
    private val notificationPlace = mutableStateOf<Pair<UUID, MapPlaceKind>?>(null)
    private val sharedPlaylist = mutableStateOf<PlaylistLinkRequest?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receivePlace(intent)
        receivePlaylist(intent)
    }

    private fun receivePlaylist(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND || intent.type != "text/plain") return
        val text = runCatching { intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() }.getOrNull()
        intent.removeExtra(Intent.EXTRA_TEXT)
        intent.clipData = null
        val link = text?.let(::parsePlaylistLink) ?: return
        sharedPlaylist.value?.let { playlistLinks.take(it.key) }
        sharedPlaylist.value = playlistLinks.store(link)
    }

    private fun receivePlace(intent: Intent) {
        if (intent.action != PLACE_EVENT_ACTION) return
        notificationPlace.value = intent.getStringExtra(PLACE_EVENT_ID)?.let {
            val kind = intent.getStringExtra(PLACE_EVENT_KIND) ?: MapPlaceKind.CITY.name
            runCatching { UUID.fromString(it) to MapPlaceKind.valueOf(kind) }.getOrNull()
        }
        intent.removeExtra(PLACE_EVENT_ID)
        intent.removeExtra(PLACE_EVENT_KIND)
    }

    override fun onStop() {
        playbackCoordinator.checkpoint()
        playbackConnection.disconnect()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        haptics.attach(window.decorView)
    }

    override fun onPause() {
        haptics.detach(window.decorView)
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        receivePlace(intent)
        receivePlaylist(intent)
        lifecycleScope.launch {
            profileSession.restore()
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                profileSession.accountId.collectLatest { deviceZones.reconcile() }
            }
        }
        val settingsModel = ViewModelProvider(this)[SettingsViewModel::class.java]
        val offline = connectivity.observeOffline()
        var initialReadPending = true
        splash.setKeepOnScreenCondition {
            if (!settingsModel.state.value.initialLoading) initialReadPending = false
            initialReadPending
        }
        val trackArtwork = ViewModelProvider(this)[TrackArtworkViewModel::class.java]
        setContent {
            val settingsState = settingsModel.state.collectAsStateWithLifecycle()
            val currentSettings = settingsState.value
            AppearanceGate(currentSettings, settingsModel::retryRead) { options ->
                SoundScapeTheme(options = options) {
                    val lightBars = MaterialTheme.colorScheme.background.luminance() > LIGHT_BACKGROUND_THRESHOLD
                    SideEffect {
                        WindowCompat.getInsetsController(window, window.decorView).apply {
                            isAppearanceLightStatusBars = lightBars
                            isAppearanceLightNavigationBars = lightBars
                        }
                    }
                    CompositionLocalProvider(LocalHapticFeedbackController provides haptics) {
                        ProvideTrackArtwork(trackArtwork) {
                            SoundScapeNavHost(
                                imageLoader = imageLoader, offline = offline, placeRequest = notificationPlace,
                                consumePlace = { notificationPlace.value = null },
                                sharedPlaylist = sharedPlaylist, consumeShare = { sharedPlaylist.value = null },
                            )
                        }
                    }
                }
            }
        }
    }
}
