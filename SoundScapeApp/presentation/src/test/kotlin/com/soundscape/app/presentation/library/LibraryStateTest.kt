package com.soundscape.app.presentation.library

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.LocalContentDraft
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.MusicJourney
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.model.PlaylistSummary
import com.soundscape.app.core.domain.model.Visibility
import java.time.Instant
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryStateTest {
    @Test
    fun pagesKeepServerOrderWithoutDuplicatingOverlappingItems() {
        val first = playlist("Я", saved = false)
        val second = playlist("А", saved = false)
        val page = LibraryPage().apply(0, DomainResult.Success(Page(listOf(first), true)), 20)
        val appended = page.apply(20, DomainResult.Success(Page(listOf(first, second), false)), 2)

        assertEquals(20, page.nextOffset)
        assertEquals(listOf(first, second), appended.items)
        assertNull(appended.nextOffset)
    }

    @Test
    fun refreshRemovesRevokedSavedLinksButKeepsThemDuringTransientFailure() {
        val saved = playlist("Сохранённый", saved = true)
        val page = LibraryPage(items = listOf(saved), nextOffset = 20)
        val timeout = page.apply(0, DomainResult.Failure(DomainError.Timeout), 0)
        val forbidden = page.apply(0, DomainResult.Failure(DomainError.Forbidden), 0)
        val updated = page.apply(0, DomainResult.Success(Page(emptyList(), false)), 0)

        assertEquals(listOf(saved), timeout.items)
        assertEquals(DomainError.Timeout, timeout.error)
        assertTrue(forbidden.items.isEmpty())
        assertNull(forbidden.nextOffset)
        assertTrue(updated.items.isEmpty())
    }

    @Test
    fun ownPlaylistsAndSavedReferencesRemainDistinctWithoutSortingByTitle() {
        val own = playlist("Я", saved = false)
        val saved = playlist("А", saved = true)
        val duplicate = own.copy(saved = true)
        val state = LibraryState(collections = mapOf(
            LibrarySource.Own to LibraryPage(items = listOf(own)),
            LibrarySource.Saved to LibraryPage(items = listOf(saved, duplicate)),
        ))

        assertEquals(listOf(own, saved), state.rows(LibraryFilter.All))
        assertEquals(listOf(own, saved), state.rows(LibraryFilter.Playlists))
        assertTrue(state.rows(LibraryFilter.Favorites).isEmpty())
    }

    @Test
    fun draftReplacesItsServerVersionInPlaceAndNewDraftAppends() {
        val own = playlist("Серверный", saved = false)
        val second = playlist("Второй", saved = false)
        val changed = draft(own.id, "Изменённый")
        val new = draft(UUID.randomUUID(), "Новый")
        val state = LibraryState(
            collections = mapOf(LibrarySource.Own to LibraryPage(items = listOf(own, second))),
            drafts = listOf(new, changed),
        )

        assertEquals(listOf(changed, second, new), state.rows(LibraryFilter.Playlists))
        assertEquals(listOf(changed, second, new), state.rows(LibraryFilter.All))
        assertTrue(state.rows(LibraryFilter.Journeys).isEmpty())
        assertEquals(listOf(LibrarySource.Journeys), state.sources(LibraryFilter.Journeys))
        assertEquals(listOf(LibrarySource.Favorites), state.sources(LibraryFilter.Favorites))
        assertEquals(listOf(LibrarySource.Own, LibrarySource.Saved), state.sources(LibraryFilter.Playlists))
        assertEquals(LibrarySource.entries, state.sources(LibraryFilter.All))
    }

    @Test
    fun emptySectionsUseTheirOwnNoticeAndRetryIsOnlyOfferedForErrors() {
        val empty = mapOf(
            LibraryFilter.All to LibraryNotice.Empty,
            LibraryFilter.Playlists to LibraryNotice.Playlists,
            LibraryFilter.Favorites to LibraryNotice.Favorites,
            LibraryFilter.Journeys to LibraryNotice.Journeys,
        )
        empty.forEach { (filter, notice) ->
            assertEquals(notice, LibraryNotice.forState(filter, offline = false, failed = false))
            assertNull(notice.action)
            assertEquals(LibraryNotice.Error, LibraryNotice.forState(filter, offline = false, failed = true))
            assertEquals(LibraryNotice.Offline, LibraryNotice.forState(filter, offline = true, failed = true))
        }
        assertEquals(com.soundscape.app.presentation.R.string.settings_retry, LibraryNotice.Error.action)
        assertNull(LibraryNotice.Offline.action)
    }

    @Test
    fun favoriteTracksStayInTheirOwnFilterWhileJourneysAlsoAppearInAll() {
        val track = Track(UUID.randomUUID(), "Сохранённый трек", "Исполнитель", 30.seconds,
            TrackAvailability.IN_APP)
        val journey = MusicJourney(UUID.randomUUID(), UUID.randomUUID(), "Маршрут", Visibility.PRIVATE,
            emptyList(), revision = 1)
        val favorite = LibraryItem.Favorite(track)
        val route = LibraryItem.Journey(journey)
        val state = LibraryState(collections = mapOf(
            LibrarySource.Favorites to LibraryPage(items = listOf(favorite)),
            LibrarySource.Journeys to LibraryPage(items = listOf(route)),
        ))

        assertEquals(listOf(route), state.rows(LibraryFilter.All))
        assertEquals(listOf(favorite), state.rows(LibraryFilter.Favorites))
        assertEquals(listOf(route), state.rows(LibraryFilter.Journeys))
        assertEquals(track.id to track.title, favorite.id to favorite.title)
        assertEquals(journey.id to journey.title, route.id to route.title)
        assertEquals(LibraryPage(), state.page(LibrarySource.Own))
    }

    private fun draft(id: UUID, title: String): LibraryItem.Draft = LibraryItem.Draft(
        LocalContentDraft(
            id, LocalAccountScope.Account(UUID.randomUUID()),
            LocalContentInput.Playlist(PlaylistInput(title, Visibility.PRIVATE, emptyList())),
            Instant.EPOCH, revision = 1,
        ),
        title,
    )

    private fun playlist(title: String, saved: Boolean): LibraryItem.Playlist = LibraryItem.Playlist(
        PlaylistSummary(UUID.randomUUID(), UUID.randomUUID(), title, Visibility.PUBLIC, 1, false),
        saved,
    )
}
