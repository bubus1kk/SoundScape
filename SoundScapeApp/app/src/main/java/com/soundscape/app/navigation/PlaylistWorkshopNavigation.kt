package com.soundscape.app.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.model.PlaybackStatus
import com.soundscape.app.playback.PlaybackViewModel
import com.soundscape.app.presentation.generation.WorkshopPlayback
import com.soundscape.app.presentation.generation.WorkshopState
import com.soundscape.app.presentation.generation.PlaylistGeneratorScreen
import com.soundscape.app.presentation.generation.PlaylistResultScreen
import com.soundscape.app.presentation.generation.PlaylistWorkshopViewModel
import com.soundscape.app.presentation.generation.WorkshopResultTabs
import kotlinx.coroutines.flow.Flow

internal const val GENERATOR_ROUTE = "playlist/generator"
internal const val GENERATION_RESULT_ROUTE = "playlist/generator/result"

internal fun NavGraphBuilder.installWorkshopRoutes(
    controller: NavHostController,
    offline: Flow<Boolean>?,
    modelFor: @Composable (NavBackStackEntry) -> PlaylistWorkshopViewModel = { hiltViewModel(it) },
    signIn: () -> Unit = { controller.openProfileRoute(ProfileNavigation.SignIn) },
    generatorChrome: (Boolean) -> Unit = {},
    previewFor: @Composable (WorkshopState) -> WorkshopPlayback? = { null },
    resultTabRequests: Flow<String>? = null,
) {
    composable(GENERATOR_ROUTE) { entry ->
        val model = modelFor(entry)
        val state by model.state.collectAsStateWithLifecycle()
        val disconnected = offline?.collectAsStateWithLifecycle(initialValue = false)?.value ?: false
        DisposableEffect(Unit) { onDispose { generatorChrome(true) } }
        PlaylistGeneratorScreen(state, model, disconnected, { controller.popBackStack() }, signIn,
            openResult = {
                if (controller.currentBackStackEntry == entry) {
                    controller.navigate(GENERATION_RESULT_ROUTE) { launchSingleTop = true }
                }
            }, chromeVisible = generatorChrome)

    }
    composable(GENERATION_RESULT_ROUTE) { entry ->
        val parent = remember(entry) { controller.getBackStackEntry(GENERATOR_ROUTE) }
        val model = modelFor(parent)
        val state by model.state.collectAsStateWithLifecycle()
        val disconnected = offline?.collectAsStateWithLifecycle(initialValue = false)?.value ?: false
        val preview = previewFor(state)
        val tabs = resultTabRequests?.let { requests ->
            remember(entry, requests) {
                WorkshopResultTabs(requests) { route ->
                    if (controller.currentBackStackEntry == entry) {
                        controller.goToTab(route)
                        if (route == AppDestination.Library.route && model.state.value.draft?.confirmed == true) {
                            controller.currentBackStackEntry?.savedStateHandle?.set(PLAYLIST_EDITOR_RESULT, true)
                        }
                    }
                }
            }
        }
        PlaylistResultScreen(state, model, disconnected, { controller.popBackStack() }, signIn, preview,
            openSaved = { id ->
                if (controller.currentBackStackEntry == entry) {
                    controller.openNested(playlistViewerRoute(id, AppDestination.Music.route))
                }
            }, tabs = tabs)
    }
}

@Composable
internal fun workshopPreview(state: WorkshopState, player: PlaybackViewModel): WorkshopPlayback {
    val playback = player.state.collectAsStateWithLifecycle()
    val playing by remember(playback) {
        derivedStateOf {
            val current = playback.value
            current.queue.current?.trackId?.takeIf {
                current.status == PlaybackStatus.PLAYING || current.status == PlaybackStatus.BUFFERING
            }
        }
    }
    return WorkshopPlayback(playing) { index ->
        val tracks = state.draft?.tracks.orEmpty().map { item ->
            val metadata = state.metadata[item.id]
            PlaybackTrack(item.id, metadata?.title, metadata?.artists, metadata?.credits.orEmpty())
        }
        val selected = tracks.getOrNull(index) ?: return@WorkshopPlayback
        val current = player.state.value
        val sameTrack = selected.id == current.queue.current?.trackId
        val resume = current.status == PlaybackStatus.PAUSED &&
            current.queue.entries.map { it.trackId } == tracks.map { it.id }
        if (sameTrack && (resume || selected.id == playing)) player.toggle() else player.play(tracks, index)
    }
}
