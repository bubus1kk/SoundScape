package com.soundscape.app.core.data.offline

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.database.SoundScapeDatabase
import com.soundscape.app.core.domain.model.ConflictChoice
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.JourneyInput
import com.soundscape.app.core.domain.model.JourneyStop
import com.soundscape.app.core.domain.model.JourneyStopKind
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.OfflineEdit
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.SyncOperation
import com.soundscape.app.core.domain.model.SyncOperationState
import com.soundscape.app.core.domain.model.Visibility
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Real Room tests for leases, account partitions, conflicts and durable prepared requests. */
class RoomOutboxTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "outbox-${UUID.randomUUID()}.db"
    private val clock = TestClock()
    private var database = open()
    private val a = UUID.randomUUID()
    private val b = UUID.randomUUID()
    private val owner = LocalAccountScope.Account(a)
    private val input = PlaylistInput("Local", Visibility.PRIVATE, listOf(UUID.randomUUID()))

    @After fun cleanup() { database.close(); context.deleteDatabase(name) }

    @Test fun claimRecoveryKeepsPreparedRequestAndRejectsLateCompletion() = runBlocking {
        val drafts = RoomContentDrafts(database, clock)
        val outbox = RoomSyncOutbox(database, clock)
        val draft = drafts.save(owner, UUID.randomUUID(), LocalContentInput.Playlist(input), null, null).value()
        val queued = outbox.submission.submit(draft).value()
        assertEquals(queued.identity.idempotencyKey, drafts.observe(owner).first().single().queuedOperation)
        assertTrue(outbox.submission.submit(draft) is DomainResult.Failure)
        assertTrue(outbox.observe(b).first().isEmpty())
        assertTrue(drafts.observe(LocalAccountScope.Account(b)).first().isEmpty())

        val first = checkNotNull(outbox.claim(a).value())
        val payload = """{"id":"${draft.id}","idempotencyKey":"${queued.identity.idempotencyKey}"}"""
        assertEquals(payload, outbox.delivery.persistPrepared(first, payload).value())
        database.close()
        database = open()

        val reopened = RoomSyncOutbox(database, clock)
        assertNull(reopened.claim(a).value())
        clock.advance(16.minutes.inWholeMilliseconds)
        val retry = checkNotNull(reopened.claim(a).value())
        assertEquals(first.operation.identity, retry.operation.identity)
        assertEquals(payload, reopened.delivery.prepared(retry).value())
        assertEquals(payload, reopened.delivery.persistPrepared(retry, "different").value())
        assertTrue(reopened.finish(first, DomainResult.Success(Unit)) is DomainResult.Failure)
        reopened.delivery.finishWithRemote(retry, DomainResult.Success(Unit), null, 1).value()
        assertTrue(reopened.observe(a).first().isEmpty())
        val submitted = RoomContentDrafts(database, clock).observe(owner).first().single()
        assertNull(submitted.queuedOperation)
        assertEquals(1L, submitted.basedOnServerRevision)
        assertTrue(reopened.enqueue(queued) is DomainResult.Success)
        assertNull(reopened.claim(a).value())
    }

    @Test fun conflictBlocksOnlyItsObjectAndRebaseUsesANewKey() = runBlocking {
        val outbox = RoomSyncOutbox(database, clock)
        val first = operation(UUID.randomUUID())
        val dependent = operation(first.identity.objectId)
        val independent = operation(UUID.randomUUID())
        listOf(first, dependent, independent).forEach { outbox.enqueue(it).value() }
        val claim = checkNotNull(outbox.claim(a).value())
        assertEquals(first.identity, claim.operation.identity)
        outbox.delivery.finishWithRemote(claim, DomainResult.Failure(DomainError.VersionConflict),
            RemoteConflictVersion(4, """{"title":"server"}"""), null).value()
        val next = checkNotNull(outbox.claim(a).value())
        assertEquals(independent.identity, next.operation.identity)
        outbox.finish(next, DomainResult.Failure(DomainError.RateLimited(3.minutes))).value()
        assertNull(outbox.claim(a).value())
        assertEquals(clock.millis() + 3.minutes.inWholeMilliseconds, outbox.delivery.nextWake(a))
        val failed = outbox.observe(a).first().first()
        assertEquals("""{"title":"server"}""", outbox.conflict(failed)?.payload)
        assertTrue(outbox.resolve(failed, ConflictChoice.KeepLocal(first.identity.idempotencyKey, 4))
            is DomainResult.Failure)
        val key = UUID.randomUUID()
        outbox.resolve(failed, ConflictChoice.KeepLocal(key, 4)).value()
        val rebased = checkNotNull(outbox.claim(a).value())
        assertEquals(key, rebased.operation.identity.idempotencyKey)
        assertEquals(4L, rebased.operation.identity.expectedRevision)
        assertNull(outbox.delivery.prepared(rebased).value())
        assertFalse(outbox.observe(a).first().isEmpty())
    }

    @Test fun dependentJourneyWaitsForItsLocalPlaylistToExistOnServer() = runBlocking {
        val outbox = RoomSyncOutbox(database, clock)
        val playlist = UUID.randomUUID()
        val draft = RoomContentDrafts(database, clock).save(owner, playlist, LocalContentInput.Playlist(input),
            null, null).value()
        val stops = listOf(JourneyStop(UUID.randomUUID(), JourneyStopKind.PLACE),
            JourneyStop(UUID.randomUUID(), JourneyStopKind.PLACE))
        val journey = SyncOperation(MutationIdentity(a, UUID.randomUUID(), UUID.randomUUID()),
            OfflineEdit.Journey(JourneyInput("Dependent", Visibility.PRIVATE, stops, playlist)))
        outbox.enqueue(journey).value()
        assertNull(outbox.claim(a).value())
        outbox.submission.submit(draft).value()
        val claim = checkNotNull(outbox.claim(a).value())
        assertEquals(playlist, claim.operation.identity.objectId)
        outbox.delivery.finishWithRemote(claim, DomainResult.Success(Unit), null, 1).value()
        assertEquals(journey.identity, checkNotNull(outbox.claim(a).value()).operation.identity)
    }

    @Test fun serverChoiceDiscardsSubmittedDraftAndPermanentRejectionDoesNotRetry() = runBlocking {
        val drafts = RoomContentDrafts(database, clock)
        val outbox = RoomSyncOutbox(database, clock)
        val draft = drafts.save(owner, UUID.randomUUID(), LocalContentInput.Playlist(input), null, null).value()
        outbox.submission.submit(draft).value()
        val pending = checkNotNull(outbox.claim(a).value())
        outbox.delivery.finishWithRemote(pending, DomainResult.Failure(DomainError.VersionConflict),
            RemoteConflictVersion(4, """{"title":"server"}"""), null).value()
        val conflict = outbox.observe(a).first().single()
        outbox.resolve(conflict, ConflictChoice.KeepRemote).value()
        assertTrue(drafts.observe(owner).first().isEmpty())
        assertTrue(outbox.observe(a).first().isEmpty())

        val rejected = operation(UUID.randomUUID())
        outbox.enqueue(rejected).value()
        val claim = checkNotNull(outbox.claim(a).value())
        outbox.finish(claim, DomainResult.Failure(DomainError.Validation("title", "invalid"))).value()
        clock.advance(30.minutes.inWholeMilliseconds)
        assertTrue(outbox.observe(a).first().single().state is SyncOperationState.Rejected)
        assertNull(outbox.claim(a).value())
        assertNull(outbox.delivery.nextWake(a))
    }

    private fun open() = Room.databaseBuilder(context, SoundScapeDatabase::class.java, name).build()
    private fun operation(id: UUID) = SyncOperation(MutationIdentity(a, id, UUID.randomUUID(), 1),
        OfflineEdit.Playlist(input))
    private fun <T> DomainResult<T>.value(): T = (this as DomainResult.Success).value

    private class TestClock : Clock() {
        private var current = Instant.ofEpochMilli(10_000)
        fun advance(millis: Long) { current = current.plusMillis(millis) }
        override fun instant(): Instant = current
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = Clock.fixed(current, zone)
    }
}
