package com.soundscape.app.navigation

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import com.soundscape.app.playback.HomeFavoriteViewModel
import com.soundscape.app.playback.LocalOpenFullPlayer
import com.soundscape.app.playback.LocalPlaybackFavorite
import com.soundscape.app.playback.PlaybackBar
import com.soundscape.app.playback.PlaybackViewModel

@Composable
internal fun PlaybackUiBindings(
    controller: NavHostController, playback: PlaybackViewModel?, content: @Composable () -> Unit,
) {
    val favorite = if (playback == null) null else hiltViewModel<HomeFavoriteViewModel>()
    val openPlayer: (() -> Unit)? = if (playback == null) null else {
        { controller.navigate(FULL_PLAYER_ROUTE) { launchSingleTop = true } }
    }
    CompositionLocalProvider(LocalOpenFullPlayer provides openPlayer, LocalPlaybackFavorite provides favorite,
        content = content)
}

@Composable
internal fun DefaultBottomChrome(
    entry: NavBackStackEntry?, playback: PlaybackViewModel?, generatorChrome: Boolean, controller: NavHostController,
) {
    Column {
        if (playback != null) PlaybackBar(playback)
        val route = entry?.destination?.route
        if (showsBottomBar(route, generatorChrome)) {
            val selected = when (route) {
                MAP_PLACE_ROUTE -> AppDestination.Map.route
                SEARCH_ROUTE -> entry?.arguments?.getString("origin")
                GENERATOR_ROUTE, GENERATION_RESULT_ROUTE -> AppDestination.Music.route
                else -> if (route?.startsWith("profile") == true) AppDestination.Library.route else route
            }
            AppBottomBar(selected, personalProfile = route == ProfileNavigation.Own) { destination ->
                controller.goToTab(destination.route)
            }
        }
    }
}

private fun showsBottomBar(route: String?, generatorChrome: Boolean): Boolean = when (route) {
    ProfileNavigation.Edit, ProfileNavigation.SignIn -> false
    GENERATOR_ROUTE -> generatorChrome
    else -> route?.startsWith(SETTINGS_ROUTE_PREFIX) != true
}
