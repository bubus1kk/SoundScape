package com.soundscape.app

import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.ListeningEvent
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.repository.PlaybackController
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.TrackMetadata
import com.soundscape.app.core.domain.repository.TrackMetadataReader
import com.soundscape.app.debug.OfflineAcceptanceResources
import com.soundscape.app.navigation.HistoryRow
import com.soundscape.app.navigation.HistoryTrackLookup
import com.soundscape.app.navigation.ListeningHistoryViewModel
import com.soundscape.app.playback.PlaybackResources
import dagger.hilt.android.EntryPointAccessors
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

/** Exercises the existing history route's action model against its real Room repository. */
class ListeningHistoryActionsTest {
    @Test
    fun switchingAccountsStartsHistoryAtTheFirstPage() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.applicationContext as SoundScapeApplication
        val graph = EntryPointAccessors.fromApplication(app, OfflineAcceptanceResources::class.java)
        val history = EntryPointAccessors.fromApplication(app, PlaybackResources::class.java).history()
        val firstAccount = LocalAccountScope.Account(UUID.randomUUID())
        val secondAccount = LocalAccountScope.Account(UUID.randomUUID())
        val profile = object : ProfileSession by app.profile {
            override val accountId = MutableStateFlow<UUID?>(firstAccount.userId)
        }
        val model = ListeningHistoryViewModel(profile, history, HistoryTrackLookup(graph.trackMetadata(), EmptyHistoryCatalog), graph.playback())
        val secondEntry = ListeningEvent(UUID.randomUUID(), UUID.randomUUID(), Instant.now())
        try {
            repeat(PageRequest().limit + 1) { index ->
                history.record(firstAccount, ListeningEvent(UUID.randomUUID(), UUID.randomUUID(),
                    Instant.now().plusSeconds(index.toLong())))
            }
            history.record(secondAccount, secondEntry)
            model.awaitRows(PageRequest().limit)
            model.next()
            model.awaitRows(1)

            profile.accountId.value = secondAccount.userId
            val loaded = withTimeout(5_000) { model.state.first { it?.scope == secondAccount } }
            val page = (checkNotNull(loaded).page as DomainResult.Success).value
            assertEquals(listOf(secondEntry.id), page.items.map { it.event.id })
            assertEquals(0, model.position.value)
            profile.accountId.value = firstAccount.userId
            model.awaitRows(PageRequest().limit)
            assertEquals(0, model.position.value)
            profile.accountId.value = null
            withTimeout(5_000) { model.state.first { it?.scope == LocalAccountScope.Guest } }
            assertEquals(0, model.position.value)
        } finally {
            history.clear(firstAccount)
            history.clear(secondAccount)
        }
    }

    @Test
    fun latePlaybackErrorCannotAffectANewSignInWithTheSameAccount() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.applicationContext as SoundScapeApplication
        val graph = EntryPointAccessors.fromApplication(app, OfflineAcceptanceResources::class.java)
        val history = EntryPointAccessors.fromApplication(app, PlaybackResources::class.java).history()
        val owner = UUID.randomUUID()
        val scope = LocalAccountScope.Account(owner)
        val profile = object : ProfileSession by app.profile {
            override val accountId = MutableStateFlow<UUID?>(owner)
            override val signInIdentity = MutableStateFlow<UUID?>(UUID.randomUUID())
        }
        val started = CompletableDeferred<Unit>()
        val response = CompletableDeferred<DomainResult<Unit>>()
        val playback = object : PlaybackController by graph.playback() {
            override suspend fun play(tracks: List<PlaybackTrack>, startIndex: Int): DomainResult<Unit> {
                started.complete(Unit)
                return response.await()
            }
        }
        val model = ListeningHistoryViewModel(profile, history, HistoryTrackLookup(graph.trackMetadata(), EmptyHistoryCatalog), playback)
        val event = ListeningEvent(UUID.randomUUID(), UUID.randomUUID(), Instant.now())
        model.play(scope, HistoryRow(event, PlaybackTrack(event.trackId, "Delayed playback")))
        withTimeout(5_000) { started.await() }
        withContext(Dispatchers.Main) {
            profile.signInIdentity.value = UUID.randomUUID()
            response.complete(DomainResult.Failure(DomainError.Network))
            yield()
            assertNull(model.actionError.value)
        }
    }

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
        val model = ListeningHistoryViewModel(profile, history, HistoryTrackLookup(graph.trackMetadata(), EmptyHistoryCatalog), playback)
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


private object EmptyHistoryCatalog : TrackMetadataReader {
    override suspend fun read(ids: List<UUID>) = DomainResult.Success(emptyList<TrackMetadata>())
}
