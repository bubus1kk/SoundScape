package com.soundscape.app.core.data.offline

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.database.SoundScapeDatabase
import com.soundscape.app.core.domain.model.DiaryEntry
import com.soundscape.app.core.domain.model.DiaryInput
import com.soundscape.app.core.domain.model.DiaryQuery
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.repository.MusicDiary
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.Visibility
import java.time.Clock
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EntryDraftsTest {
    private inline fun SoundScapeDatabase.withDatabase(block: (SoundScapeDatabase) -> Unit) {
        try {
            block(this)
        } finally {
            close()
        }
    }

    @Test fun playlistAndPinDraftsCanBeReopenedAndEditedWithoutLosingNewerChanges() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val owner = LocalAccountScope.Account(UUID.randomUUID())
        val track = UUID.randomUUID()
        val playlist = LocalContentInput.Playlist(PlaylistInput("Title", Visibility.PRIVATE, listOf(track, track)))
        val pin = LocalContentInput.Pin(title = "Pin", trackIds = listOf(track))
        val name = "drafts-$track.db"
        fun open() = Room.databaseBuilder(context, SoundScapeDatabase::class.java, name).build()
        try {
            open().withDatabase { database ->
                val drafts = RoomContentDrafts(database, Clock.systemUTC())
                for (input in listOf(playlist, pin)) {
                    assertTrue(drafts.save(owner, UUID.randomUUID(), input, null, 2) is DomainResult.Success)
                }
            }
            open().withDatabase { database ->
                val drafts = RoomContentDrafts(database, Clock.systemUTC())
                assertTrue(drafts.observe(LocalAccountScope.Guest).first().isEmpty())
                val restored = drafts.observe(owner).first()
                assertEquals(setOf(playlist, pin), restored.map { it.input }.toSet())
                for (draft in restored) {
                    val updated = if (draft.input == pin) pin.copy(title = "Updated")
                    else playlist.copy(input = playlist.input.copy(title = "Updated"))
                    assertTrue(drafts.save(owner, draft.id, updated, draft.revision, 2) is DomainResult.Success)
                    assertTrue(drafts.delete(owner, draft.id, draft.revision) is DomainResult.Failure)
                    assertEquals(updated, drafts.observe(owner).first().first { it.id == draft.id }.input)
                }
            }
        } finally { context.deleteDatabase(name) }
    }

    @Test fun onlyExplicitSaveWritesAndFailureKeepsTheOriginalRevision() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val owner = UUID.randomUUID()
        val entry = DiaryEntry(UUID.randomUUID(), owner, "First", LocalDate.of(2026, 12, 1),
            listOf(UUID.randomUUID()), emptyList(), 3, locationName = "Place")
        val input = DiaryInput("Second", entry.date, entry.trackIds, entry.visibility, locationName = "Place")
        val calls = mutableListOf<MutationIdentity>()
        val remote = object : MusicDiary {
            override suspend fun get(id: UUID) = error("Unexpected read")
            override suspend fun create(id: UUID, input: DiaryInput) = error("Unexpected creation")
            override suspend fun update(id: UUID, expectedRevision: Long, input: DiaryInput) = error("Unexpected update")
            override suspend fun list(query: DiaryQuery) = error("Unexpected list")
            override suspend fun delete(mutation: MutationIdentity) = error("Unexpected deletion")
            override suspend fun save(mutation: MutationIdentity, input: DiaryInput): DomainResult<DiaryEntry> {
                calls += mutation
                return if (calls.size == 1) DomainResult.Failure(DomainError.Network)
                else DomainResult.Success(entry.copy(title = input.title, revision = 4))
            }
        }
        val name = "edit-${entry.id}.db"
        fun open() = Room.databaseBuilder(context, SoundScapeDatabase::class.java, name).build()
        try {
            open().withDatabase { database ->
                assertTrue(EntryDrafts(database, remote).save(entry, input, true) is DomainResult.Success)
            }
            open().withDatabase { database ->
                val drafts = EntryDrafts(database, remote)
                assertTrue(drafts.observe(UUID.randomUUID()).first().isEmpty())
                val restored = drafts.observe(owner).first().single()
                assertEquals(entry.copy(title = "Second"), restored)
                assertTrue(calls.isEmpty())
                assertEquals(DomainResult.Failure(DomainError.Network), drafts.save(restored, input, false))
                assertEquals(restored, drafts.read(owner, entry.id))
                assertTrue(drafts.save(restored, input, false) is DomainResult.Success)
                assertEquals(null, drafts.read(owner, entry.id))
                assertEquals(2, calls.size)
                assertEquals(3L, calls.first().expectedRevision)
                assertEquals(calls.first(), calls.last())
            }
        } finally { context.deleteDatabase(name) }
    }
}
