package com.soundscape.app.navigation

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import coil3.ImageLoader
import com.soundscape.app.playback.PlaybackViewModel
import com.soundscape.app.presentation.home.HomeLayout

private val wideRailRoutes = setOf(DIARY_ROUTE, "$DIARY_ROUTE/{entryId}", AppDestination.Map.route, MAP_PLACE_ROUTE)

internal fun ownsNavigationChrome(route: String?, layout: HomeLayout): Boolean {
    val profileRail = layout == HomeLayout.Tablet &&
        (route == ProfileNavigation.Own || route == ProfileNavigation.Public)
    val wideRail = layout != HomeLayout.Portrait && route in wideRailRoutes
    val journeyRail = layout != HomeLayout.Portrait &&
        (route == JOURNEYS_ROUTE || route == "$JOURNEYS_ROUTE/{journeyId}")
    return journeyRail || profileRail || wideRail || routeOwnsTabChrome(route) || route == FULL_PLAYER_ROUTE ||
        route == COORDINATE_PICKER_ROUTE || route == PIN_EDITOR_ROUTE
}

internal fun NavGraphBuilder.installProfileWithChrome(
    controller: NavHostController,
    imageLoader: ImageLoader?,
    personalContent: @Composable ((() -> Unit) -> Unit)?,
    layout: HomeLayout,
    playback: PlaybackViewModel?,
    snackbar: SnackbarHostState,
) {
    installProfileRoutes(controller, imageLoader, personalContent, playback, { content ->
        LibraryRouteChrome(controller, layout, playback, snackbar, content)
    }) { content ->
        if (layout == HomeLayout.Tablet) LibraryRouteChrome(controller, layout, playback, snackbar, content)
        else content()
    }
}

@Composable
internal fun LibraryRouteChrome(
    controller: NavHostController, layout: HomeLayout, playback: PlaybackViewModel?, snackbar: SnackbarHostState,
    content: @Composable () -> Unit,
) {
    if (layout == HomeLayout.Portrait) {
        content()
        return
    }
    val error = stringResource(com.soundscape.app.R.string.home_favorite_error)
    LibraryChrome(layout, playback,
        signIn = { controller.openProfileRoute(ProfileNavigation.SignIn) },
        playbackError = { snackbar.showSnackbar(error) },
        navigate = { controller.goToTab(it.route) }, content = content)
}

internal fun NavGraphBuilder.installDiaryRoutes(
    controller: NavHostController, imageLoader: ImageLoader?, layout: HomeLayout, playback: PlaybackViewModel?,
    snackbar: SnackbarHostState, mapTilerKey: String,
) {
    composable("$DIARY_ROUTE/{entryId}") {
        LibraryRouteChrome(controller, layout, playback, snackbar) {
            DiaryEntryRoute(controller, snackbar, imageLoader, mapTilerKey, it)
        }
    }
    installDiaryEditor(controller, imageLoader)
    composable(DIARY_ROUTE) {
        LibraryRouteChrome(controller, layout, playback, snackbar) {
            DiaryRoute(controller, imageLoader, mapTilerKey)
        }
    }
}
