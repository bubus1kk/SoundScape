package com.soundscape.app

import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.ListeningEvent
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.repository.PlaybackController
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.debug.OfflineAcceptanceResources
import com.soundscape.app.navigation.HistoryRow
import com.soundscape.app.navigation.ListeningHistoryViewModel
import com.soundscape.app.playback.PlaybackResources
import dagger.hilt.android.EntryPointAccessors
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Exercises the existing history route's action model against its real Room repository. */
class ListeningHistoryActionsTest {
    @Test
    fun replaysDeletesClearsAndHonorsOptOut() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.applicationContext as SoundScapeApplication
        val graph = EntryPointAccessors.fromApplication(app, OfflineAcceptanceResources::class.java)
        val history = EntryPointAccessors.fromApplication(app, PlaybackResources::class.java).history()
        val owner = UUID.randomUUID()
        val scope = LocalAccountScope.Account(owner)
        val profile = object : ProfileSession by app.profile {
            override val accountId = MutableStateFlow<UUID?>(owner)
        }
        val played = MutableStateFlow<List<PlaybackTrack>>(emptyList())
        val playback = object : PlaybackController by graph.playback() {
            override suspend fun play(tracks: List<PlaybackTrack>, startIndex: Int): DomainResult<Unit> {
                played.value = tracks
                return DomainResult.Success(Unit)
            }
        }
        val model = ListeningHistoryViewModel(profile, history, graph.trackMetadata(), playback)
        val first = ListeningEvent(UUID.randomUUID(), UUID.randomUUID(), Instant.now())
        val second = ListeningEvent(UUID.randomUUID(), UUID.randomUUID(), Instant.now().plusSeconds(1))
        try {
            history.record(scope, first)
            history.record(scope, second)
            val entries = model.awaitRows(2)
            model.play(scope, entries.first())
            assertEquals(second.trackId, withTimeout(5_000) { played.first { it.isNotEmpty() } }.single().id)
            model.delete(scope, entries.first())
            assertEquals(first.id, model.awaitRows(1).single().event.id)
            model.clear(scope)
            assertTrue(model.awaitRows(0).isEmpty())
            model.setEnabled(scope, false)
            withTimeout(5_000) { history.enabled(scope).first { !it } }
            history.record(scope, second)
            assertTrue((history.list(scope, PageRequest()) as DomainResult.Success).value.items.isEmpty())
        } finally {
            history.clear(scope)
            history.setEnabled(scope, true)
        }
    }

    private suspend fun ListeningHistoryViewModel.awaitRows(count: Int): List<HistoryRow> {
        val result = withTimeout(5_000) {
            state.first { loaded -> (loaded?.page as? DomainResult.Success)?.value?.items?.size == count }
        }
        return (checkNotNull(result).page as DomainResult.Success).value.items
    }
}
