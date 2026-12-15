package com.soundscape.app.presentation.home

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PlaylistSummary
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.ArtistCredit
import java.util.UUID

/** One local history entry, including entries whose catalog metadata is no longer available. */
data class HomeRecording(
    val id: UUID,
    val track: Track?,
    val title: String? = track?.title,
    val artist: String? = track?.artist,
    val credits: List<ArtistCredit> = emptyList(),
)

/** Retains the last successful list during reloads and failed refreshes. */
data class HomeShelf<T>(val items: List<T>? = null, val error: DomainError? = null)

/** The music sections displayed alongside the existing city viewport. */
data class HomeFeed(
    val recent: DomainResult<List<HomeRecording>>? = null,
    val playlists: HomeShelf<PlaylistSummary> = HomeShelf(),
    val offline: Boolean = false,
) {
    internal val hasMusic: Boolean
        get() = (recent as? DomainResult.Success)?.value?.isNotEmpty() == true || !playlists.items.isNullOrEmpty()

    internal fun showsRefreshBanner(state: HomeUiState): Boolean {
        val cityRefreshFailed = (state as? HomeUiState.Content)?.refreshError != null
        return hasMusic && (cityRefreshFailed || playlists.error != null)
    }

    /** A feed-level error is useful only when no loaded section can still be displayed. */
    internal fun showsUnavailable(state: HomeUiState): Boolean {
        return state is HomeUiState.Error && !hasMusic && playlists.error != null
    }
}

internal enum class HomeSection {
    Header, Failure, Refresh, LandscapeMusic, Recent, Recommendations, WideCreation, Cities, PortraitCreation,
}

/** The order in which the user encounters the sections of an approved SS01 variant. */
internal fun HomeFeed.sections(state: HomeUiState, layout: HomeLayout): List<HomeSection> = buildList {
    if (layout == HomeLayout.Portrait) add(HomeSection.Header)
    if (showsUnavailable(state)) {
        add(HomeSection.Failure)
        return@buildList
    }
    if (showsRefreshBanner(state)) add(HomeSection.Refresh)
    if (layout == HomeLayout.Landscape) {
        add(HomeSection.LandscapeMusic)
    } else {
        add(HomeSection.Recent)
        add(HomeSection.Recommendations)
    }
    if (layout == HomeLayout.Tablet) add(HomeSection.WideCreation)
    add(HomeSection.Cities)
    when (layout) {
        HomeLayout.Portrait -> add(HomeSection.PortraitCreation)
        HomeLayout.Landscape -> add(HomeSection.WideCreation)
        HomeLayout.Tablet -> Unit
    }
}

internal val HomeShelf<*>.isLoading: Boolean
    get() = items == null && error == null
