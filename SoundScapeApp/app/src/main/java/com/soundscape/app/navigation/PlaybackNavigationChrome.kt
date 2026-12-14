package com.soundscape.app.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import com.soundscape.app.R
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.playback.HomeFavoriteViewModel
import com.soundscape.app.playback.HomePlaybackBar
import com.soundscape.app.playback.LocalOpenFullPlayer
import com.soundscape.app.playback.LocalPlaybackFavorite
import com.soundscape.app.playback.PlaybackViewModel
import com.soundscape.app.presentation.home.HomeLayout
import com.soundscape.app.presentation.settings.SettingsPage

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
    layout: HomeLayout, snackbar: SnackbarHostState, resultTab: (String) -> Unit,
) {
    val route = entry?.destination?.route
    when (route) {
        ProfileNavigation.SignIn, ProfileNavigation.Register, ProfileNavigation.Confirm, ProfileNavigation.Recovery ->
            return
    }
    Column {
        if (playback != null) RouteHomePlaybackBar(playback, layout, controller, snackbar)
        if (route == SettingsPage.Cache.route) {
            Spacer(
                Modifier.fillMaxWidth().windowInsetsBottomHeight(WindowInsets.navigationBars)
                    .background(SoundScapeTheme.colors.surface),
            )
        }
        if (showsBottomBar(route, generatorChrome)) {
            val selected = when (route) {
                MAP_PLACE_ROUTE -> AppDestination.Map.route
                SEARCH_ROUTE -> entry?.arguments?.getString("origin")
                GENERATOR_ROUTE, GENERATION_RESULT_ROUTE, LISTENING_HISTORY_ROUTE -> AppDestination.Music.route
                else -> if (route?.startsWith("profile") == true) AppDestination.Library.route else route
            }
            AppBottomBar(selected, personalProfile = route == ProfileNavigation.Own) { destination ->
                if (controller.currentDestination?.route == GENERATION_RESULT_ROUTE) resultTab(destination.route)
                else controller.goToTab(destination.route)
            }
        }
    }
}

@Composable
internal fun RouteHomePlaybackBar(
    playback: PlaybackViewModel, layout: HomeLayout, controller: NavHostController, snackbar: SnackbarHostState,
) {
    val failure = stringResource(R.string.home_favorite_error)
    HomePlaybackBar(playback, layout, { controller.openProfileRoute(ProfileNavigation.SignIn) }) {
        snackbar.showSnackbar(failure)
    }
}

private fun showsBottomBar(route: String?, generatorChrome: Boolean): Boolean = when (route) {
    ProfileNavigation.Edit, ProfileNavigation.SignIn, DIARY_EDITOR_ROUTE -> false
    GENERATOR_ROUTE -> generatorChrome
    LISTENING_HISTORY_ROUTE -> true
    else -> route?.startsWith(SETTINGS_ROUTE_PREFIX) != true
}
