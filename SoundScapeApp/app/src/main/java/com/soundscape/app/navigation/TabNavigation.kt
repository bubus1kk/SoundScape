package com.soundscape.app.navigation

import androidx.navigation.NavHostController

private val roots = AppDestination.entries.map { it.route }.toSet()
internal val searchOrigins = AppDestination.entries.associateBy { "search/${it.route}" }

/** Navigation chrome and the full player must agree about the tab behind a destination. */
internal fun activeTab(route: String?, origin: String? = null): AppDestination {
    val search = searchOrigins[route]
    return when {
        search != null -> search
        route == PLAYLIST_VIEWER_ROUTE -> AppDestination.entries.firstOrNull { it.route == origin }
            ?: AppDestination.Music
        route == MAP_PLACE_ROUTE || route == AppDestination.Map.route -> AppDestination.Map
        route == AppDestination.Library.route || route == PLAYLIST_EDITOR_ROUTE ||
            route?.startsWith("profile") == true -> AppDestination.Library
        else -> AppDestination.Music
    }
}

// Save a single entry at a time. Navigation associates a saved stack with its first
// destination, so saving a root together with its children also replays the children.
private fun String?.retainsInput() = this == GENERATOR_ROUTE || this in searchOrigins

private fun NavHostController.leaveChildren(): Boolean {
    while (currentDestination?.route !in roots && previousBackStackEntry != null) {
        val top = requireNotNull(currentDestination)
        if (!popBackStack(top.id, inclusive = true, saveState = top.route.retainsInput())) return false
    }
    return currentDestination?.route in roots
}

internal fun NavHostController.goToTab(route: String) {
    if (route !in roots || !leaveChildren() || currentDestination?.route == route) return
    // Music is the permanent start entry. Never restore an old child stack over it.
    val root = requireNotNull(currentDestination)
    if (root.route != AppDestination.Music.route && !popBackStack(root.id, inclusive = true, saveState = true)) return
    if (route != AppDestination.Music.route) {
        navigate(route) {
            launchSingleTop = true
            restoreState = true
        }
    }
}

/** Only an explicit visit may resume a search or the generator. Back still pops normally. */
internal fun NavHostController.openNested(route: String) {
    if (currentDestination?.route == route) return
    // The wide playlist header can reopen the search that led to this playlist.
    if (route in searchOrigins && previousBackStackEntry?.destination?.route == route) {
        popBackStack()
        return
    }
    navigate(route) {
        launchSingleTop = true
        restoreState = route.retainsInput()
    }
}
