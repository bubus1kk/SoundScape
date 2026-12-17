package com.soundscape.app.navigation

import com.soundscape.app.core.domain.model.DiaryEntry
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MediaReference
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DiaryEntryReadTest {
    private val owner = DiaryOwner(UUID.randomUUID(), UUID.randomUUID())
    private val id = UUID.randomUUID()
    private val entry = DiaryEntry(id, owner.account, "Trip", LocalDate.of(2026, 9, 22),
        List(3) { UUID.randomUUID() }, List(10) { MediaReference("photo-$it") }, 3, locationName = "Berlin")

    @Test fun retryPreservesOrderedAttachmentsAndReplacesOfflineSnapshot() {
        val retained = entryResult(owner, id, entry, DomainResult.Failure(DomainError.Network))
        assertEquals(entry, retained.entry)
        val newer = entry.copy(revision = 4, photos = entry.photos.reversed(), trackIds = entry.trackIds.reversed())
        assertEquals(EntryRead(newer), entryResult(owner, id, retained.entry, DomainResult.Success(newer)))
    }

    @Test fun denialDeletionAndExpiredSessionDiscardCachedContent() {
        listOf(DomainError.NotFound, DomainError.Forbidden, DomainError.Unauthenticated).forEach {
            assertEquals(EntryRead(error = it), entryResult(owner, id, entry, DomainResult.Failure(it)))
        }
    }

    @Test fun staleAccountAndOtherRecordCannotSupplyEvenAnOfflineFallback() {
        val other = DiaryOwner(UUID.randomUUID(), UUID.randomUUID())
        assertNull(entryResult(other, id, entry, DomainResult.Success(entry)).entry)
        assertNull(entryResult(other, id, entry, DomainResult.Failure(DomainError.Timeout)).entry)
        assertNull(entryResult(owner, UUID.randomUUID(), entry, DomainResult.Success(entry)).entry)
    }
}
