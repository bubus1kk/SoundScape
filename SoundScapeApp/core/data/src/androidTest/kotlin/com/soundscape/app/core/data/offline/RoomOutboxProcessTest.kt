package com.soundscape.app.core.data.offline

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.database.SoundScapeDatabase
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.Visibility
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Run save and restore in separate processes with an explicit force-stop between them. */
class RoomOutboxProcessTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val phase = InstrumentationRegistry.getArguments().getString("offlineOutboxPhase")
    private val dbName = "isolated-outbox-process-fixture.db"
    private val owner = LocalAccountScope.Account(UUID.fromString("fc21f192-bd3f-42a4-9ace-e7291de88980"))
    private val draftId = UUID.fromString("82cca26a-4cd9-40f9-8175-e12ec75f566e")
    private val track = UUID.fromString("d299ca9b-db4f-49c6-98df-042a772eba88")

    @Test fun preparedRequestAndDraftSurviveForceStop() = runBlocking<Unit> {
        assumeTrue("Select the save or restore phase", phase == "save" || phase == "restore")
        val save = phase == "save"
        if (save) context.deleteDatabase(dbName)
        val start = Instant.ofEpochSecond(10_000)
        val clock = Clock.fixed(if (save) start else start.plusSeconds(1_000), ZoneOffset.UTC)
        val database = Room.databaseBuilder(context, SoundScapeDatabase::class.java, dbName).build()
        try {
            val drafts = RoomContentDrafts(database, clock)
            val outbox = RoomSyncOutbox(database, clock)
            if (save) {
                val input = LocalContentInput.Playlist(PlaylistInput("Retained draft", Visibility.PRIVATE, listOf(track)))
                val draft = drafts.save(owner, draftId, input, null, null).value()
                val operation = outbox.submission.submit(draft).value()
                val claim = checkNotNull(outbox.claim(owner.userId).value())
                outbox.delivery.persistPrepared(claim, prepared(operation.identity.idempotencyKey)).value()
            } else {
                val draft = drafts.observe(owner).first().single()
                assertEquals(draftId, draft.id)
                val key = checkNotNull(draft.queuedOperation)
                val claim = checkNotNull(outbox.claim(owner.userId).value())
                assertEquals(key, claim.operation.identity.idempotencyKey)
                assertEquals(prepared(key), outbox.delivery.prepared(claim).value())
                outbox.delivery.finishWithRemote(claim, DomainResult.Success(Unit), null, 1).value()
                assertTrue(outbox.observe(owner.userId).first().isEmpty())
            }
        } finally {
            database.close()
            if (!save) context.deleteDatabase(dbName)
        }
    }

    private fun prepared(key: UUID) = """{"playlistId":"$draftId","idempotencyKey":"$key"}"""
    private fun <T> DomainResult<T>.value() = (this as DomainResult.Success).value
}
