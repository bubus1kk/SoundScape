package com.soundscape.app.playback

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PlaybackQueue
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.core.domain.model.PlaybackStatus
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.model.QueueEntry
import com.soundscape.app.core.domain.model.RepeatMode
import com.soundscape.app.core.domain.model.UserProfile
import com.soundscape.app.core.domain.repository.PlaybackSourceResolver
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.TrackMetadata
import com.soundscape.app.device.DiscoveryPlayback
import java.net.URI
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackCoordinatorTest {
    @Test
    fun pinnedTrackResolvesOnTapAndUsesPlayerOrExternalHandlerWithIndependentFailures() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val session = Session()
            val fixture = fixture(session)
            val track = TrackMetadata(UUID.randomUUID(), "Recording", "Artist", 30_000)
            val inApp = source(track.id)
            val external = PlaybackSource.External(track.id, URI("https://track.invalid/external"))
            var result: DomainResult<PlaybackSource> = DomainResult.Success(inApp)
            val requests = mutableListOf<UUID>()
            val sources = object : PlaybackSourceResolver {
                override suspend fun resolve(trackId: UUID): DomainResult<PlaybackSource> {
                    requests += trackId
                    return result
                }
            }
            val model = DiscoveryPlayback(fixture.controller, sources, session)
            val opened = mutableListOf<URI>()
            var failures = 0
            backgroundScope.launch { model.pinFailures.collect { failures++ } }
            runCurrent()
            assertTrue(requests.isEmpty())

            model.playPinTrack(track) { opened.add(it) }
            runCurrent()
            assertEquals(inApp, fixture.engine.source)
            assertEquals(track.title, fixture.controller.state.value.tracks[track.id]?.title)
            assertTrue(fixture.resolved.isEmpty())

            result = DomainResult.Success(external)
            model.playPinTrack(track) { opened.add(it) }
            runCurrent()
            assertEquals(listOf(external.uri), opened)
            assertEquals(1, fixture.engine.loads)

            for (error in listOf(DomainError.SourceUnavailable(), DomainError.RateLimited())) {
                result = DomainResult.Failure(error)
                model.playPinTrack(track) { error("Unavailable track cannot open a URL") }
                runCurrent()
            }
            assertEquals(2, failures)
            assertEquals(List(4) { track.id }, requests)
            assertEquals(1, fixture.engine.loads)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun playlistStartAppliesShuffleAndSelectsExactDuplicateOccurrence() = runTest {
        val fixture = fixture()
        val player = fixture.controller
        val first = UUID.randomUUID()
        val second = UUID.randomUUID()
        val entries = listOf(first, second, first).map { QueueEntry(UUID.randomUUID(), it) }
        val metadata = listOf(first, second).associateWith { PlaybackTrack(it) }
        player.setRepeat(RepeatMode.ALL)

        assertEquals(DomainResult.Success(Unit), player.playQueue(entries, metadata, entries.last().id, shuffle = true))
        runCurrent()
        val shuffled = player.state.value.queue
        assertEquals(entries, shuffled.entries)
        assertEquals(entries.last().id, shuffled.currentId)
        assertEquals(entries.last().id, shuffled.shuffleOrder?.first())
        assertEquals(entries.map(QueueEntry::id).toSet(), shuffled.shuffleOrder?.toSet())
        assertEquals(RepeatMode.ALL, shuffled.repeat)
        assertEquals(listOf(first), fixture.resolved)

        assertEquals(DomainResult.Success(Unit), player.playQueue(entries, metadata, entries[1].id, shuffle = false))
        runCurrent()
        assertNull(player.state.value.queue.shuffleOrder)
        assertEquals(entries, player.state.value.queue.entries)
        assertEquals(entries[1].id, player.state.value.queue.currentId)
    }

    @Test
    fun duplicateTrackOccurrencesAndCurrentPositionSurviveQueueEdits() = runTest {
        val fixture = fixture()
        val track = PlaybackTrack(UUID.randomUUID(), "First")
        val other = PlaybackTrack(UUID.randomUUID(), "Second")
        val player = fixture.controller
        player.play(listOf(track, other, track), 2)
        runCurrent()
        val initial = player.state.value.queue
        val current = checkNotNull(initial.currentId)
        assertNotEquals(initial.entries.first().id, current)
        assertEquals(track.id, fixture.engine.source?.trackId)
        assertEquals(listOf(track.id), fixture.resolved)

        player.seek(2.seconds)
        player.move(current, 0)
        val next = QueueEntry(UUID.randomUUID(), other.id)
        val last = QueueEntry(UUID.randomUUID(), track.id)
        player.insertNext(next)
        player.append(last)
        val originalOrder = player.state.value.queue.entries
        assertEquals(listOf(current, next.id, initial.entries[0].id, initial.entries[1].id, last.id),
            originalOrder.map(QueueEntry::id))
        player.setShuffle(true)
        val shuffled = player.state.value.queue
        assertEquals(originalOrder.map(QueueEntry::id).toSet(), shuffled.shuffleOrder?.toSet())
        player.move(current, shuffled.entries.lastIndex)
        player.setShuffle(false)
        assertEquals(originalOrder, player.state.value.queue.entries)
        assertEquals(current, player.state.value.queue.currentId)
        assertEquals(2.seconds, player.state.value.position)
        assertEquals(1, fixture.engine.loads)

        player.remove(current)
        runCurrent()
        assertEquals(next.id, player.state.value.queue.currentId)
        assertEquals(0, fixture.engine.positionMs)
        assertEquals(other.id, fixture.engine.source?.trackId)
    }

    @Test
    fun naturalCompletionAndManualNavigationFollowRepeatRules() = runTest {
        val fixture = fixture()
        val player = fixture.controller
        player.play(List(2) { PlaybackTrack(UUID.randomUUID()) })
        runCurrent()
        val entries = player.state.value.queue.entries
        player.setRepeat(RepeatMode.ONE)
        fixture.status(PlaybackStatus.ENDED)
        runCurrent()
        assertEquals(entries[0].id, fixture.engine.occurrence)
        assertEquals(1, fixture.engine.loads)
        player.next()
        runCurrent()
        assertEquals(entries[1].id, fixture.engine.occurrence)
        assertEquals(DomainResult.Failure(DomainError.NotFound), player.next())
        player.setRepeat(RepeatMode.ALL)
        fixture.status(PlaybackStatus.ENDED)
        runCurrent()
        assertEquals(entries[0].id, fixture.engine.occurrence)
        player.previous()
        runCurrent()
        assertEquals(entries[1].id, fixture.engine.occurrence)
        player.setRepeat(RepeatMode.OFF)
        fixture.status(PlaybackStatus.ENDED)
        assertEquals(PlaybackStatus.ENDED, player.state.value.status)
        player.remove(entries[1].id)
        assertNull(player.state.value.queue.currentId)
        player.remove(entries[0].id)
        assertTrue(player.state.value.queue.entries.isEmpty())
        assertEquals(DomainResult.Failure(DomainError.NotFound), player.resume())
    }

    @Test
    fun fastSelectionAndSameAccountReloginRejectLateResponses() = runTest {
        val pending = mutableMapOf<UUID, Continuation<DomainResult<PlaybackSource>>>()
        val session = Session(UUID.randomUUID())
        val fixture = fixture(session = session) { track -> suspendCoroutine { pending[track] = it } }
        val player = fixture.controller
        val first = PlaybackTrack(UUID.randomUUID())
        val second = PlaybackTrack(UUID.randomUUID())
        player.play(listOf(first, second))
        runCurrent()
        val secondEntry = player.state.value.queue.entries.last()
        player.select(secondEntry.id)
        runCurrent()
        pending.getValue(first.id).resume(DomainResult.Success(source(first.id)))
        runCurrent()
        assertEquals(0, fixture.engine.loads)
        session.signInIdentity.value = UUID.randomUUID()
        pending.getValue(second.id).resume(DomainResult.Success(source(second.id)))
        runCurrent()
        assertEquals(PlaybackQueue(), player.state.value.queue)
        assertNull(fixture.engine.occurrence)
        assertNull(fixture.store.value)
    }

    @Test
    fun externalOnlyRequiresAnExplicitActionAndAutomaticAdvanceIsBounded() = runTest {
        val external = UUID.randomUUID()
        val link = PlaybackSource.External(external, URI("https://provider.example/recording/track"), "TEST")
        val fixture = fixture { track ->
            DomainResult.Success(if (track == external) link else source(track))
        }
        val player = fixture.controller
        player.play(listOf(PlaybackTrack(external)))
        runCurrent()
        assertEquals(link, player.state.value.external)
        assertEquals(0, fixture.engine.loads)
        player.setRepeat(RepeatMode.ALL)
        player.next()
        runCurrent()
        assertEquals(link, player.state.value.external)
        assertEquals(2, fixture.resolved.size)

        val playable = PlaybackTrack(UUID.randomUUID())
        player.play(listOf(playable, PlaybackTrack(external), playable))
        runCurrent()
        fixture.status(PlaybackStatus.ENDED)
        runCurrent()
        assertEquals(player.state.value.queue.entries.last().id, fixture.engine.occurrence)
        assertNull(player.state.value.external)
        assertEquals(1, player.state.value.skippedExternal)
        assertEquals(2, fixture.engine.loads)
    }

    @Test
    fun refreshPreservesPositionAndASecondRejectionStops() = runTest {
        val fixture = fixture()
        val track = PlaybackTrack(UUID.randomUUID())
        val player = fixture.controller
        player.play(listOf(track))
        runCurrent()
        fixture.engine.positionMs = 2_750
        val rejected = PlaybackFailure(DomainError.Forbidden, refreshSource = true)
        fixture.engine.failure = rejected
        player.onEngineEvent()
        runCurrent()
        assertEquals(2, fixture.engine.loads)
        assertEquals(2_750L, fixture.engine.positionMs)
        assertFalse(checkNotNull(fixture.engine.source).cacheAllowed)
        assertFalse(checkNotNull(fixture.engine.source).downloadAllowed)
        fixture.engine.failure = rejected
        player.onEngineEvent()
        runCurrent()
        assertEquals(2, fixture.engine.loads)
        assertEquals(DomainError.Forbidden, player.state.value.error)
        assertEquals(PlaybackStatus.FAILED, player.state.value.status)
    }

    @Test
    fun repeatedExpiredSourcesAreBoundedAndNetworkErrorsStayTyped() = runTest {
        val expired = fixture { DomainResult.Success(source(it).copy(expiresAt = Instant.EPOCH)) }
        val offline = fixture { DomainResult.Failure(DomainError.Timeout) }
        val track = PlaybackTrack(UUID.randomUUID())
        expired.controller.play(listOf(track))
        offline.controller.play(listOf(track))
        runCurrent()
        assertEquals(2, expired.resolved.size)
        assertEquals(0, expired.engine.loads)
        assertEquals(DomainError.PlaybackSourceExpired(track.id), expired.controller.state.value.error)
        assertEquals(DomainError.Timeout, offline.controller.state.value.error)
        assertEquals(1, offline.resolved.size)
    }

    @Test
    fun controlledHttpFailuresDistinguishRetryAndSourceRefresh() {
        assertEquals(DomainError.RateLimited(12.seconds),
            httpPlaybackFailure(429, mapOf("retry-after" to listOf("12"))).error)
        assertFalse(httpPlaybackFailure(429, emptyMap()).refreshSource)
        assertEquals(DomainError.Unauthenticated, httpPlaybackFailure(401, emptyMap()).error)
        assertTrue(httpPlaybackFailure(401, emptyMap()).refreshSource)
        assertTrue(httpPlaybackFailure(403, emptyMap()).refreshSource)
        assertEquals(DomainError.NotFound, httpPlaybackFailure(404, emptyMap()).error)
        assertFalse(httpPlaybackFailure(404, emptyMap()).refreshSource)
    }

    @Test
    fun queueEditsDuringResolutionKeepSeekPositionAndCancelRemovedOccurrence() = runTest {
        val first = PlaybackTrack(UUID.randomUUID())
        val next = PlaybackTrack(UUID.randomUUID())
        lateinit var pending: Continuation<DomainResult<PlaybackSource>>
        val fixture = fixture { id ->
            if (id == first.id) suspendCoroutine { pending = it } else DomainResult.Success(source(id))
        }
        val playback = fixture.controller
        playback.play(listOf(first, next))
        runCurrent()
        val current = checkNotNull(playback.state.value.queue.currentId)
        playback.move(current, 1)
        playback.move(current, 0)
        playback.remove(current)
        playback.seek(3.seconds)
        pending.resume(DomainResult.Success(source(first.id)))
        runCurrent()
        assertEquals(1, fixture.engine.loads)
        assertEquals(next.id, fixture.engine.source?.trackId)
        assertEquals(3_000L, fixture.engine.positionMs)
    }

    @Test
    fun restoreIsSilentAndLogoutClearsTheSnapshot() = runTest {
        val session = Session(UUID.randomUUID())
        val track = PlaybackTrack(UUID.randomUUID(), "Saved title")
        val item = QueueEntry(UUID.randomUUID(), track.id)
        val queue = PlaybackQueue(listOf(item), item.id, RepeatMode.ALL, listOf(item.id))
        val store = Store(PlaybackSnapshot(session.accountId.value, queue, 4_520L, mapOf(track.id to track)))
        val fixture = fixture(session = session, store = store)
        val player = fixture.controller
        runCurrent()
        assertEquals(queue, player.state.value.queue)
        assertEquals(4_520.milliseconds, player.state.value.position)
        assertEquals(PlaybackStatus.PAUSED, player.state.value.status)
        assertTrue(fixture.resolved.isEmpty())
        player.resume()
        runCurrent()
        assertEquals(listOf(track.id), fixture.resolved)
        assertEquals(4_520, fixture.engine.positionMs)
        session.signOut()
        runCurrent()
        assertNull(store.value)
        assertTrue(player.state.value.queue.entries.isEmpty())
        assertNull(fixture.engine.source)
    }

    @Test
    fun actualPlayingTriggersHistoryOnceAndPauseDoesNotAdvance() = runTest {
        val fixture = fixture()
        val player = fixture.controller
        val track = PlaybackTrack(UUID.randomUUID())
        val starts = mutableListOf<PlaybackStarted>()
        backgroundScope.launch { player.historyStarts.collect { starts += it } }
        player.play(listOf(track))
        runCurrent()
        assertEquals(PlaybackStatus.BUFFERING, player.state.value.status)
        assertTrue(starts.isEmpty())
        fixture.status(PlaybackStatus.PLAYING)
        runCurrent()
        assertEquals(listOf(track.id), starts.map { it.event.trackId })
        player.pause()
        fixture.status(PlaybackStatus.PAUSED)
        assertEquals(PlaybackStatus.PAUSED, player.state.value.status)
        player.resume()
        fixture.status(PlaybackStatus.PLAYING)
        runCurrent()
        assertEquals(1, starts.size)
        assertEquals(1, fixture.engine.loads)
    }

    private fun TestScope.fixture(
        session: Session = Session(),
        store: Store = Store(),
        resolver: suspend (UUID) -> DomainResult<PlaybackSource> = { DomainResult.Success(source(it)) },
    ): Fixture {
        val calls = mutableListOf<UUID>()
        val port = object : PlaybackSourceResolver {
            override suspend fun resolve(trackId: UUID): DomainResult<PlaybackSource> {
                calls += trackId
                return resolver(trackId)
            }
        }
        val controller = PlaybackCoordinator(port, session, store, { false }, backgroundScope,
            StandardTestDispatcher(testScheduler), Clock.fixed(Instant.ofEpochSecond(2), ZoneOffset.UTC))
        return Fixture(controller, Engine().also(controller::attach), store, calls)
    }

    private class Fixture(
        val controller: PlaybackCoordinator,
        val engine: Engine,
        val store: Store,
        val resolved: List<UUID>,
    ) {
        fun status(value: PlaybackStatus) {
            engine.status = value
            controller.onEngineEvent()
        }
    }

    private class Engine : PlaybackEngine {
        override var occurrence: UUID? = null
        override var positionMs = 0L
        override val durationMs = 10_000L
        override var status = PlaybackStatus.IDLE
        override var requested = false
        override var failure: PlaybackFailure? = null
        var loads = 0
        var source: PlaybackSource.InApp? = null

        override fun load(id: UUID, track: PlaybackTrack, source: PlaybackSource.InApp, positionMs: Long) {
            loads++
            this.source = source
            occurrence = id
            this.positionMs = positionMs
            requested = true
            failure = null
            status = PlaybackStatus.BUFFERING
        }

        override fun clear() {
            occurrence = null
            source = null
            requested = false
        }

        override fun play() { requested = true }
        override fun pause() { requested = false }
        override fun seek(positionMs: Long) { this.positionMs = positionMs }
    }

    private class Session(id: UUID? = null) : ProfileSession {
        override val accountId = MutableStateFlow(id)
        override val signInIdentity = MutableStateFlow(id?.let { UUID.randomUUID() })
        override suspend fun restore() = Unit
        override suspend fun signOut() {
            accountId.value = null
            signInIdentity.value = null
        }
        override suspend fun currentUser() = DomainResult.Success(null)
        override suspend fun signIn(email: String, password: String): DomainResult<UserProfile> =
            DomainResult.Failure(DomainError.InvalidCredentials)
    }

    private class Store(var value: PlaybackSnapshot? = null) : PlaybackPersistence {
        override fun read() = value
        override fun write(snapshot: PlaybackSnapshot?) { value = snapshot }
    }

    companion object {
        private fun source(id: UUID) = PlaybackSource.InApp(id, URI("https://example.test/track"))
    }
}
