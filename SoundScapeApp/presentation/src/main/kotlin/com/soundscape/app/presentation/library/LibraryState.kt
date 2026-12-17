package com.soundscape.app.presentation.library

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.LocalContentDraft
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.MusicJourney
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PlaylistSummary
import com.soundscape.app.core.domain.model.Track
import java.util.UUID

enum class LibrarySource { Own, Saved, Favorites, Journeys }

enum class LibraryFilter { All, Playlists, Favorites, Journeys }

data class LibraryOwner(val account: UUID, val signIn: UUID)

sealed interface LibraryItem {
    val id: UUID
    val title: String

    data class Playlist(val summary: PlaylistSummary, val saved: Boolean) : LibraryItem {
        override val id get() = summary.id
        override val title get() = summary.title
    }

    data class Favorite(val track: Track) : LibraryItem {
        override val id get() = track.id
        override val title get() = track.title
    }

    data class Journey(val journey: MusicJourney) : LibraryItem {
        override val id get() = journey.id
        override val title get() = journey.title
    }

    data class Draft(val draft: LocalContentDraft, override val title: String) : LibraryItem {
        override val id get() = draft.id
    }
}

data class LibraryPage(
    val items: List<LibraryItem> = emptyList(),
    val nextOffset: Int? = 0,
    val loading: Boolean = true,
    val error: DomainError? = null,
) {
    fun apply(offset: Int, result: DomainResult<Page<LibraryItem>>, readCount: Int): LibraryPage = when (result) {
        is DomainResult.Success -> {
            val page = result.value
            val previous = if (offset == 0) emptyList() else items
            val next = (offset + readCount).takeIf { page.hasMore && readCount > 0 }
            LibraryPage((previous + page.items).distinctBy(LibraryItem::id), next, loading = false)
        }
        is DomainResult.Failure -> {
            if (result.error.blocksAccess()) LibraryPage(nextOffset = null, loading = false, error = result.error)
            else copy(loading = false, error = result.error)
        }
    }
}

private fun DomainError.blocksAccess() =
    this == DomainError.Forbidden || this == DomainError.Unauthenticated || this == DomainError.NotFound ||
        this is DomainError.SessionUnavailable

data class LibraryState(
    val owner: LibraryOwner? = null,
    val collections: Map<LibrarySource, LibraryPage> = emptyMap(),
    val drafts: List<LibraryItem.Draft> = emptyList(),
) {
    fun page(source: LibrarySource): LibraryPage = collections[source] ?: LibraryPage()

    fun sources(filter: LibraryFilter): List<LibrarySource> = when (filter) {
        LibraryFilter.All -> listOf(
            LibrarySource.Own, LibrarySource.Saved, LibrarySource.Favorites, LibrarySource.Journeys,
        )
        LibraryFilter.Playlists -> listOf(LibrarySource.Own, LibrarySource.Saved)
        LibraryFilter.Favorites -> listOf(LibrarySource.Favorites)
        LibraryFilter.Journeys -> listOf(LibrarySource.Journeys)
    }

    fun rows(filter: LibraryFilter): List<LibraryItem> {
        val own = page(LibrarySource.Own).items
        val saved = page(LibrarySource.Saved).items.filterNot { link -> own.any { it.id == link.id } }
        val journeys = page(LibrarySource.Journeys).items
        val playlistDrafts = drafts.filter { it.draft.input is LocalContentInput.Playlist }
        val journeyDrafts = drafts.filter { it.draft.input is LocalContentInput.Journey }
        val savedJourneyIds = journeys.mapTo(mutableSetOf(), LibraryItem::id)
        val journeyRows = journeys + journeyDrafts.filterNot { it.id in savedJourneyIds }
        return when (filter) {
            LibraryFilter.All -> withDrafts(own, playlistDrafts) + saved + journeyRows +
                drafts.filter { it.draft.input is LocalContentInput.Pin }
            LibraryFilter.Playlists -> withDrafts(own, playlistDrafts) + saved
            LibraryFilter.Favorites -> page(LibrarySource.Favorites).items
            LibraryFilter.Journeys -> journeyRows
        }
    }
}

private fun withDrafts(items: List<LibraryItem>, drafts: List<LibraryItem.Draft>): List<LibraryItem> {
    val byId = drafts.associateBy { it.id }
    val ids = items.mapTo(mutableSetOf(), LibraryItem::id)
    return items.map { byId[it.id] ?: it } + drafts.filterNot { it.id in ids }
}
