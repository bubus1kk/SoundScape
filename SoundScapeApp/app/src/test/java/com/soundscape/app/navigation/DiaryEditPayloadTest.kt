package com.soundscape.app.navigation

import com.soundscape.app.core.domain.model.DiaryDraftInput
import com.soundscape.app.core.domain.model.DiaryEntry
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.domain.model.Visibility
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Test

class DiaryEditPayloadTest {
    @Test fun privatePinAllowsPrivateEntryWithoutBodyAfterPublicAttempt() {
        val form = DiaryFormState(DiaryDraftInput("City", LocalDate.now(), trackIds = listOf(UUID.randomUUID()),
            musicPinId = UUID.randomUUID(), visibility = Visibility.PUBLIC))
        form.pinVisibility = Visibility.PRIVATE
        assertEquals(true, form.valid)
        assertEquals(true, form.restrictedPin)
        form.visibility = Visibility.PRIVATE
        assertEquals(false, form.restrictedPin)
        assertEquals(false, DiaryFormStatus(false, false, false).saveLocally(form.valid))
        form.pinVisibility = Visibility.PUBLIC
        form.visibility = Visibility.UNLISTED
        assertEquals(false, form.restrictedPin)
    }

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

    @Test
    fun newEntryRequiresLocationDateTitleAndMusicButAllowsEmptyBody() {
        val form = DiaryFormState(DiaryDraftInput())
        assertEquals(Visibility.PRIVATE, form.visibility)
        form.title = "Title"
        form.date = LocalDate.of(2026, 12, 16)
        form.place = "City"
        assertEquals(false, form.valid)
        form.tracks = listOf(UUID.randomUUID())
        assertEquals(true, form.valid)
        form.place = ""
        assertEquals(false, form.valid)
        form.pin = UUID.randomUUID()
        assertEquals(true, form.valid)
        form.date = null
        assertEquals(false, form.valid)
    }

    @Test
    fun editedEntryIncludesOnlyRetainedPhotosAndChosenTracks() {
        val entry = DiaryEntry(UUID.randomUUID(), UUID.randomUUID(), "Before", LocalDate.of(2026, 12, 16),
            listOf(UUID.randomUUID()), listOf(MediaReference("owned/a"), MediaReference("owned/b")), 9)
        val form = DiaryFormState(DiaryDraftInput(title = entry.title, eventDate = entry.date))
        form.removed = listOf(0)
        form.tracks = listOf(UUID.randomUUID())
        form.visibility = Visibility.UNLISTED
        val edited = form.editInput(entry)
        assertEquals(entry.photos.drop(1), edited.photos)
        assertEquals(form.tracks, edited.trackIds)
        assertEquals(Visibility.UNLISTED, edited.visibility)
    }

    @Test
    fun reorderedTracksKeepTheirOrderInDraftAndServerEdit() {
        val ids = List(3) { UUID.randomUUID() }
        val input = DiaryDraftInput(trackIds = ids)
        val form = DiaryFormState(input)
        form.moveTrack(0, 2)
        val expected = listOf(ids[1], ids[2], ids[0])
        assertEquals(expected, form.input(input).trackIds)
        val entry = DiaryEntry(UUID.randomUUID(), UUID.randomUUID(), "Before", LocalDate.now(), ids, emptyList(), 1)
        assertEquals(expected, form.editInput(entry).trackIds)
        form.moveTrack(2, 0)
        assertEquals(ids, form.tracks)
    }

    @Test
    fun singleButtonPublishesOnlyWhenReadyAndOnline() {
        val state = DiaryFormStatus(busy = false, offline = false, error = false)
        assertEquals(false, state.saveLocally(valid = true))
        assertEquals(true, state.saveLocally(valid = false))
        assertEquals(true, state.copy(offline = true).saveLocally(valid = true))
        assertEquals(true, state.copy(conflict = true).saveLocally(valid = true))
    }
}
