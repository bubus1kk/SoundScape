package com.soundscape.app.presentation.journey

import com.soundscape.app.core.domain.model.JourneyStop
import com.soundscape.app.core.domain.model.JourneyStopKind
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.DomainResult
import kotlin.time.Duration.Companion.seconds
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Test

class JourneyFormTest {
    private fun stop(title: String, kind: JourneyStopKind, lat: Double, lon: Double) =
        Waypoint(JourneyStop(UUID.randomUUID(), kind), title,
            (GeoPoint.create(lat, lon) as DomainResult.Success).value, true)

    private val form = JourneyForm(
        title = "Ночные огни Европы", description = "От парижских улиц до вечернего Берлина.",
        stops = listOf(stop("Париж, Франция", JourneyStopKind.PLACE, 48.86, 2.35),
            stop("Берлин, Германия", JourneyStopKind.PIN, 52.52, 13.41)),
        tracks = listOf(Track(UUID.randomUUID(), "Midnight City", "M83", 243.seconds, TrackAvailability.IN_APP),
            Track(UUID.randomUUID(), "Nightcall", "Kavinsky", 258.seconds, TrackAvailability.EXTERNAL_ONLY),
            Track(UUID.randomUUID(), "Blinding Lights", "The Weeknd", 200.seconds, TrackAvailability.IN_APP)),
    )

    @Test fun durationAndSaveReflectCurrentOrder() {
        assertEquals("11:41", form.preview.totalDuration.clock())
        assertEquals("7:23", form.preview.inAppDuration.clock())
        val reordered = form.copy(stops = form.stops.reversed(), tracks = form.tracks.reversed())
        assertEquals(form.stops.last().stop, reordered.input().stops.first())
        assertEquals(form.tracks.last().id, reordered.input().newTrackIds?.first())
        assertEquals(reordered.input(), reordered.input())
    }

    @Test fun validateRouteAndPrivacy() {
        assertEquals(true, form.valid)
        assertEquals(false, form.copy(stops = form.stops.take(1)).valid)
        assertEquals(false, form.copy(stops = form.stops + form.stops.first()).valid)
        assertEquals(false, form.copy(stops = form.stops.map { it.copy(point = null) }).valid)
        assertEquals(false, form.copy(stops = form.stops.map { it.copy(isPublic = false) }).preview.canGenerate)
        assertEquals(false, form.copy(title = " ").valid)
    }

    @Test fun preserveExistingLinkUnlessEdited() {
        val existing = form.copy(playlist = UUID.randomUUID(), original = form.tracks.map { it.id })
        assertEquals(existing.playlist, existing.input().playlistId)
        assertEquals(null, existing.input().newTrackIds)
        assertEquals(null, existing.copy(tracks = emptyList()).input().playlistId)
        assertEquals(existing.replacement, existing.copy(tracks = existing.tracks.reversed()).input().playlistId)
    }
}
