package com.soundscape.app.presentation.home

import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.MapPlace
import com.soundscape.app.core.domain.model.MapPlaceKind
import com.soundscape.app.core.domain.model.PlaylistSummary
import com.soundscape.app.core.domain.model.Visibility
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeFeedTest {
    private val error = DomainError.Network
    private val unavailable = HomeFeed(
        recent = DomainResult.Success(emptyList()),
        playlists = HomeShelf(error = error),
        offline = true,
    )

    @Test
    fun allSourcesFailingWithoutContentShowTheWholeFeedFallback() {
        assertTrue(unavailable.showsUnavailable(HomeUiState.Error(error)))
        assertFalse(unavailable.showsUnavailable(HomeUiState.Empty()))
        assertFalse(unavailable.showsUnavailable(HomeUiState.Loading))
        assertFalse(HomeFeed().showsUnavailable(HomeUiState.Error(error)))
    }

    @Test
    fun historyAndCachedPublicShelvesKeepTheirContentDuringRefreshFailures() {
        val viewportError = HomeUiState.Error(error)
        val recording = HomeRecording(UUID.randomUUID(), track = null)
        val playlist = PlaylistSummary(
            UUID.randomUUID(), UUID.randomUUID(), "Public", Visibility.PUBLIC, revision = 1, isEditorial = false,
        )
        val city = MapPlace(
            UUID.randomUUID(), MapPlaceKind.CITY, "City",
            (GeoPoint.create(0.0, 0.0) as DomainResult.Success).value,
        )

        assertFalse(unavailable.copy(recent = DomainResult.Success(listOf(recording))).showsUnavailable(viewportError))
        assertFalse(unavailable.copy(playlists = HomeShelf(listOf(playlist), error)).showsUnavailable(viewportError))
        assertFalse(unavailable.showsUnavailable(HomeUiState.Content(listOf(city), fromCache = true)))
    }

    @Test
    fun portraitCarouselCentersTheSecondTileAcrossWidthsWithoutSkippingTheFirst() {
        assertEquals(59.5.dp, centeredPlaylistOffset(361.dp))
        assertEquals(90.dp, centeredPlaylistOffset(300.dp))
        assertEquals(0.dp, centeredPlaylistOffset(500.dp))
        assertEquals(148.dp, centeredPlaylistOffset(100.dp))
    }

    @Test
    fun eachHomeVariantPreservesItsOwnContentInsets() {
        for ((layout, horizontal, top) in listOf(
            Triple(HomeLayout.Portrait, 16.dp, 0.dp),
            Triple(HomeLayout.Landscape, 14.dp, 9.dp),
            Triple(HomeLayout.Tablet, 24.dp, 22.dp),
        )) {
            val padding = homeContentPadding(layout)
            assertEquals(horizontal, padding.calculateLeftPadding(LayoutDirection.Ltr))
            assertEquals(horizontal, padding.calculateRightPadding(LayoutDirection.Ltr))
            assertEquals(top, padding.calculateTopPadding())
        }
    }

    @Test
    fun onlyTabletPlacesCreationBeforeTheCityShelf() {
        val state = HomeUiState.Empty()
        assertEquals(
            listOf(HomeSection.Header, HomeSection.Recent, HomeSection.Recommendations, HomeSection.Cities,
                HomeSection.PortraitCreation),
            unavailable.sections(state, HomeLayout.Portrait),
        )
        assertEquals(
            listOf(HomeSection.LandscapeMusic, HomeSection.Cities, HomeSection.WideCreation),
            unavailable.sections(state, HomeLayout.Landscape),
        )
        assertEquals(
            listOf(HomeSection.Recent, HomeSection.Recommendations, HomeSection.WideCreation, HomeSection.Cities),
            unavailable.sections(state, HomeLayout.Tablet),
        )
    }

    @Test
    fun refreshBannerRequiresRetainedMusicAndDoesNotReplaceTheShelves() {
        val state = HomeUiState.Content(emptyList(), fromCache = true, refreshError = error)
        val recording = HomeRecording(UUID.randomUUID(), track = null)
        val retained = unavailable.copy(recent = DomainResult.Success(listOf(recording)))
        assertFalse(unavailable.showsRefreshBanner(state))
        assertTrue(retained.showsRefreshBanner(state))
        assertTrue(retained.showsRefreshBanner(HomeUiState.Empty()))
        assertEquals(
            listOf(HomeSection.Header, HomeSection.Failure),
            unavailable.sections(HomeUiState.Error(error), HomeLayout.Portrait),
        )
        assertEquals(HomeSection.Refresh, retained.sections(state, HomeLayout.Portrait)[1])
    }

    @Test
    fun portraitHistoryAllowsMoreRoomWhenSystemTextIsLarge() {
        assertEquals(2, homeHistoryColumns(HomeLayout.Portrait, 1f))
        assertEquals(1, homeHistoryColumns(HomeLayout.Portrait, 1.6f))
        assertEquals(2, homeHistoryColumns(HomeLayout.Landscape, 1.6f))
        assertEquals(3, homeHistoryColumns(HomeLayout.Tablet, 1.6f))
    }
}
