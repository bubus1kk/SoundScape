package com.soundscape.app.core.domain.usecase

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.domain.model.Visibility
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Test

class MusicPinDraftInputTest {
    private val point = GeoPoint.create(48.860614123, 2.337644567).success()
    private val tracks = listOf(UUID(0, 7), UUID(0, 2))
    private val draft = LocalContentInput.Pin("Evening walk", point, tracks)

    @Test
    fun `submission reports missing required fields`() {
        assertInvalid("coordinates", draft.copy(coordinates = null))
        assertInvalid("title", draft.copy(title = " "))
        assertInvalid("trackIds", draft.copy(trackIds = emptyList()))
        assertInvalid("trackIds", draft.copy(trackIds = listOf(tracks.first(), tracks.first())))
    }

    @Test
    fun `submission preserves coordinates track order and optional fields`() {
        val moved = GeoPoint.create(-12.345678901, 179.999999999).success()
        val date = LocalDate.of(2026, 12, 14)
        val updated = draft.copy(coordinates = moved, visibility = Visibility.UNLISTED, visitDate = date,
            description = "Late evening")

        assertEquals(Visibility.PRIVATE, draft.validatedInput().success().visibility)
        assertEquals(null, draft.validatedInput().success().visitDate)
        assertEquals(null, draft.validatedInput().success().description)
        assertEquals(tracks.take(1), draft.copy(trackIds = tracks.take(1)).validatedInput().success().trackIds)
        val input = updated.validatedInput().success()
        assertEquals(moved, input.coordinates)
        assertEquals(tracks, input.trackIds)
        assertEquals(date, input.visitDate)
        assertEquals("Late evening", input.description)
        assertEquals(Visibility.UNLISTED, input.visibility)
    }

    @Test
    fun `submission preserves photo order and rejects the sixth photo`() {
        val photos = (6 downTo 1).map { MediaReference("photo-$it") }
        for (count in 0..5) {
            val ordered = photos.take(count)
            assertEquals(ordered, draft.copy(photos = ordered).validatedInput().success().photos)
        }
        assertInvalid("photos", draft.copy(photos = photos))
    }

    private fun assertInvalid(field: String, input: LocalContentInput.Pin) {
        val failure = input.validatedInput() as DomainResult.Failure
        assertEquals(field, (failure.error as DomainError.Validation).field)
    }

    private fun <T> DomainResult<T>.success(): T = (this as DomainResult.Success).value
}
