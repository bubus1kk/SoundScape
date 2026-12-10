package com.soundscape.app.presentation.playlist

import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.Playlist
import com.soundscape.app.core.domain.model.PlaylistItem
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.repository.TrackMetadata
import com.soundscape.app.presentation.home.HomeLayout
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistViewerStateTest {
    private val owner = UUID.randomUUID()
    private val repeated = Track(UUID.randomUUID(), "Ночной поезд", "Artist", 30.seconds, TrackAvailability.IN_APP)
    private val external = Track(UUID.randomUUID(), "Другой трек", "Night Bus", 10.seconds,
        TrackAvailability.EXTERNAL_ONLY)
    private val playlist = Playlist(UUID.randomUUID(), owner, "Ночь", Visibility.PUBLIC,
        listOf(repeated, external, repeated).map(::PlaylistItem), 1)

    @Test
    fun searchMatchesTitleAndArtistWithoutRenumberingOccurrences() {
        val content = PlaylistViewerContent(playlist)
        assertEquals(listOf(0, 2), content.matches("  ПОЕЗД ").map(PlaylistOccurrence::position))
        assertEquals(listOf(1), content.matches("night bus").map(PlaylistOccurrence::position))
        assertEquals(emptyList<PlaylistOccurrence>(), content.matches("absent"))
        assertEquals(listOf(0, 1, 2), content.matches("").map(PlaylistOccurrence::position))
        assertEquals(listOf(repeated.id, repeated.id), content.playable.map(PlaylistOccurrence::id))
    }

    @Test
    fun editingRequiresCurrentOwnershipAndPersonalPlaylist() {
        val content = PlaylistViewerContent(playlist)
        assertTrue(content.canEdit(owner))
        assertFalse(content.canEdit(null))
        assertFalse(content.canEdit(UUID.randomUUID()))
        assertFalse(PlaylistViewerContent(playlist.copy(isEditorial = true)).canEdit(owner))
    }

    @Test
    fun accessFailuresAreDistinctFromRefreshFailures() {
        assertTrue(PlaylistViewerState(failure = DomainError.Forbidden).inaccessible)
        assertTrue(PlaylistViewerState(failure = DomainError.NotFound).inaccessible)
        assertTrue(PlaylistViewerState(failure = DomainError.ExpiredShare).inaccessible)
        assertFalse(PlaylistViewerState(failure = DomainError.Network).inaccessible)
    }

    @Test
    fun listRegistersRepeatedOccurrenceKeysAndAnEmptyResultWithoutChangingContent() {
        val content = PlaylistViewerContent(playlist)
        assertEquals(listOf(0, 2), listKeys(content, "поезд"))
        assertEquals(listOf("no-tracks"), listKeys(content, "absent"))
        assertEquals(listOf(0, 1, 2), listKeys(content, ""))
    }

    @Test
    fun onlyVerifiedExternalTracksShowTheExternalOnlyNotice() {
        val externalContent = PlaylistViewerContent(playlist.copy(items = listOf(PlaylistItem(external))))
        assertEquals(listOf("external-notice", 0), listKeys(externalContent, ""))

        val unknown = PlaylistOccurrence(0, TrackMetadata(external.id, external.title, null, 10_000L))
        val shared = externalContent.copy(
            ownerId = null, visibility = Visibility.UNLISTED, occurrences = listOf(unknown),
        )
        assertTrue(shared.sharedOnly)
        assertEquals(listOf(0), listKeys(shared, "другой"))
        assertTrue(shared.playable.isEmpty())
    }

    @Test
    fun socialActionsRequireConnectionAndServerStateForSignedInViewers() {
        assertTrue(PlaylistViewerControls().canToggle(null))
        assertFalse(PlaylistViewerControls(signedIn = true).canToggle(null))
        assertTrue(PlaylistViewerControls(signedIn = true).canToggle(false))
        assertTrue(PlaylistViewerControls(signedIn = true).canToggle(true))
        assertFalse(PlaylistViewerControls(signedIn = true, socialOnline = false).canToggle(true))
    }

    private fun listKeys(content: PlaylistViewerContent, query: String): List<Any?> {
        val controls = PlaylistViewerControls()
        val actions = PlaylistViewerActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
        return ListPlan().apply {
            playlistRows(content, query, controls, emptyMap(), actions, HomeLayout.Portrait, Color.Transparent)
        }.keys
    }

    private class ListPlan : LazyListScope {
        val keys = mutableListOf<Any?>()

        override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
            keys.add(key)
        }

        override fun items(
            count: Int,
            key: ((Int) -> Any)?,
            contentType: (Int) -> Any?,
            itemContent: @Composable LazyItemScope.(Int) -> Unit,
        ) {
            keys.addAll(List(count) { key?.invoke(it) })
        }
    }
}
