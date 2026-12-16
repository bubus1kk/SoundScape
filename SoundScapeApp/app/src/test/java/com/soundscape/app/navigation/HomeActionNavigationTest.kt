package com.soundscape.app.navigation

import com.soundscape.app.presentation.home.HomeAction
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeActionNavigationTest {
    @Test fun tabsAndSearchKeepTheirOriginInChromeAndPlayer() {
        for (tab in AppDestination.entries) {
            assertEquals(tab, activeTab(tab.route))
            assertEquals(tab, activeTab("search/${tab.route}"))
            assertEquals(tab, activeTab(PLAYLIST_VIEWER_ROUTE, tab.route))
        }
        assertEquals(AppDestination.Music, activeTab(PLAYLIST_VIEWER_ROUTE, "unknown"))
    }

    @Test fun nestedDestinationsHaveOneActiveTab() {
        assertEquals(AppDestination.Map, activeTab(MAP_PLACE_ROUTE))
        assertEquals(AppDestination.Library, activeTab(ProfileNavigation.Own))
        assertEquals(AppDestination.Library, activeTab(ProfileNavigation.Public))
        assertEquals(AppDestination.Library, activeTab(PLAYLIST_EDITOR_ROUTE))
        assertEquals(AppDestination.Music, activeTab(GENERATOR_ROUTE))
        assertEquals(AppDestination.Music, activeTab(GENERATION_RESULT_ROUTE))
        assertEquals(AppDestination.Music, activeTab(LISTENING_HISTORY_ROUTE))
    }

    private val cityId = UUID.fromString("11111111-1111-4111-8111-111111111111")
    private val playlistId = UUID.fromString("22222222-2222-4222-8222-222222222222")

    @Test
    fun cityUsesExactCityIdRegardlessOfItsPlaylist() {
        val route = "map/place/$cityId?targetKind=CITY"
        assertEquals(route, homeActionRoute(HomeAction.City(cityId, playlistId)))
        assertEquals(route, homeActionRoute(HomeAction.City(cityId, null)))
    }

    @Test
    fun homeActionsUseExistingDestinations() {
        assertEquals(ProfileNavigation.Own, homeActionRoute(HomeAction.Profile))
        assertEquals("search/music", homeActionRoute(HomeAction.Search))
        assertEquals(GENERATOR_ROUTE, homeActionRoute(HomeAction.CreatePlaylist))
    }

    @Test
    fun playlistCardNavigatesByExactUuidToTheViewer() {
        assertEquals("playlist/$playlistId?origin=music", homeActionRoute(HomeAction.OpenPlaylist(playlistId)))
    }
}
