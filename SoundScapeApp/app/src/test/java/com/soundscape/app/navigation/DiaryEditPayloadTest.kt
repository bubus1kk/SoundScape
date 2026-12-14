package com.soundscape.app.navigation

import com.soundscape.app.core.domain.model.DiaryEntry
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.domain.model.Visibility
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Test

class DiaryEditPayloadTest {
    @Test
    fun editingTextPreservesAttachmentsLinkedPinAndVisibility() {
        val date = LocalDate.of(2026, 12, 14)
        val entry = DiaryEntry(UUID.randomUUID(), UUID.randomUUID(), "Before", date, listOf(UUID.randomUUID()),
            listOf(MediaReference("owned/photo")), 9, Visibility.PRIVATE, "City", musicPinId = UUID.randomUUID())
        val result = entry.withEditedFields(" After ", date.plusDays(1), " Other city ", "New text")
        assertEquals("After", result.title)
        assertEquals("Other city", result.locationName)
        assertEquals("New text", result.body)
        assertEquals(date.plusDays(1), result.date)
        assertEquals(entry.trackIds, result.trackIds)
        assertEquals(entry.photos, result.photos)
        assertEquals(entry.musicPinId, result.musicPinId)
        assertEquals(entry.visibility, result.visibility)
    }
}
