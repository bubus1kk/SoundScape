package com.soundscape.app.navigation

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import coil3.ImageLoader
import com.soundscape.app.playback.PlaybackViewModel
import com.soundscape.app.presentation.home.HomeLayout

internal fun ownsNavigationChrome(route: String?, layout: HomeLayout): Boolean {
    val profileRail = layout == HomeLayout.Tablet &&
        (route == ProfileNavigation.Own || route == ProfileNavigation.Public)
    return profileRail || routeOwnsTabChrome(route) || route == FULL_PLAYER_ROUTE ||
        route == COORDINATE_PICKER_ROUTE || route == PIN_EDITOR_ROUTE ||
        (layout != HomeLayout.Portrait && (route == AppDestination.Map.route || route == MAP_PLACE_ROUTE))
}

internal fun NavGraphBuilder.installProfileWithChrome(
    controller: NavHostController,
    imageLoader: ImageLoader?,
    personalContent: @Composable ((() -> Unit) -> Unit)?,
    layout: HomeLayout,
    playback: PlaybackViewModel?,
    snackbar: SnackbarHostState,
) {
    installProfileRoutes(controller, imageLoader, personalContent) { content ->
        if (layout == HomeLayout.Tablet) {
            val error = stringResource(com.soundscape.app.R.string.home_favorite_error)
            LibraryChrome(layout, playback,
                signIn = { controller.openProfileRoute(ProfileNavigation.SignIn) },
                playbackError = { snackbar.showSnackbar(error) },
                navigate = { controller.goToTab(it.route) }, content = content)
        } else content()
    }
}
