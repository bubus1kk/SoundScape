package com.soundscape.app.presentation.library

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PlaylistSummary
import com.soundscape.app.core.domain.model.Visibility
import java.util.UUID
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

    private fun playlist(title: String, saved: Boolean): LibraryItem.Playlist = LibraryItem.Playlist(
        PlaylistSummary(UUID.randomUUID(), UUID.randomUUID(), title, Visibility.PUBLIC, 1, false),
        saved,
    )
}
