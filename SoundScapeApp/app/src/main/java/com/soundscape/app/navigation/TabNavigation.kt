package com.soundscape.app.navigation

import androidx.navigation.NavHostController

private val roots = AppDestination.entries.map { it.route }.toSet()
internal val searchOrigins = AppDestination.entries.associateBy { "search/${it.route}" }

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
    val root = requireNotNull(currentDestination)
    if (root.route != AppDestination.Music.route && !popBackStack(root.id, inclusive = true, saveState = true)) return
    if (route != AppDestination.Music.route) {
        navigate(route) {
            launchSingleTop = true
            restoreState = true
        }
    }
}

internal fun NavHostController.openNested(route: String) {
    if (currentDestination?.route == route) return
    if (route in searchOrigins && previousBackStackEntry?.destination?.route == route) {
        popBackStack()
        return
    }
    navigate(route) {
        launchSingleTop = true
        restoreState = route.retainsInput()
    }
}
