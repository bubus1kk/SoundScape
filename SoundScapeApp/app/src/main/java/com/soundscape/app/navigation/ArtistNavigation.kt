package com.soundscape.app.navigation

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PlaybackTrack
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.soundscape.app.R
import com.soundscape.app.core.domain.repository.SearchCategory
import com.soundscape.app.core.domain.repository.SearchHit
import com.soundscape.app.playback.HomePlaybackBar
import com.soundscape.app.playback.PlaybackViewModel
import com.soundscape.app.presentation.home.HomeLayout
import java.util.UUID

internal const val ARTIST_PAGE_ROUTE = "artist/{artistId}?name={name}"

internal fun NavHostController.openArtist(hit: SearchHit) {
    if (hit.category == SearchCategory.ARTIST) openArtist(hit.id, hit.title)
}

internal fun NavHostController.openArtist(id: UUID?, name: String) {
    if (id == null || name.isBlank()) return
    val current = currentBackStackEntry
    if (current?.destination?.route == ARTIST_PAGE_ROUTE &&
        current.arguments?.getString("artistId") == id.toString()) return
    navigate("artist/$id?name=${Uri.encode(name)}")
}

internal fun NavGraphBuilder.installArtistPage(
    controller: NavHostController, playback: PlaybackViewModel?, layout: HomeLayout, snackbar: SnackbarHostState,
    trackLoader: @Composable () -> (suspend (UUID) -> DomainResult<List<PlaybackTrack>>) = {
        hiltViewModel<ArtistTracksViewModel>()::tracks
    },
) {
    composable(ARTIST_PAGE_ROUTE, arguments = listOf(
        navArgument("artistId") { type = NavType.StringType },
        navArgument("name") { type = NavType.StringType },
    )) { entry ->
        val artist = entry.arguments?.getString("artistId")?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        val name = entry.arguments?.getString("name")?.takeIf(String::isNotBlank)
        val failure = stringResource(R.string.full_player_action_failed)
        val loadTracks = trackLoader()
        var attempt by remember(artist) { mutableIntStateOf(0) }
        val tracks by produceState<DomainResult<List<PlaybackTrack>>?>(null, artist, attempt) {
            value = null
            if (artist != null) value = loadTracks(artist)
        }
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                ArtistPage(name?.takeIf { artist != null }, tracks,
                    play = playback?.let { it::play }, retry = { attempt++ }) { controller.popBackStack() }
            }
            if (playback != null) {
                HomePlaybackBar(playback, layout, { controller.openProfileRoute(ProfileNavigation.SignIn) }) {
                    snackbar.showSnackbar(failure)
                }
            }
            AppBottomBar(AppDestination.Music.route) { controller.goToTab(it.route) }
        }
    }
}
