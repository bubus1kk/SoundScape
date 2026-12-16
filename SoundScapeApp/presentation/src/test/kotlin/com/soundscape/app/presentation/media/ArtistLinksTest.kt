package com.soundscape.app.presentation.media

import com.soundscape.app.core.domain.model.ArtistCredit
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Test

class ArtistLinksTest {
    private val id = UUID(0, 100)
    private val credits = listOf(ArtistCredit(UUID(0, 1), "A, B"), ArtistCredit(UUID(0, 2), "C & D"))

    @Test fun onlyNameRangesAreLinks() {
        val label = "A, B, C & D"
        val text = linkedCredits(id, "$label · 3:15 · Только внешний источник", label, credits) { _, _ -> }
        val ranges = text.getLinkAnnotations(0, text.length)
        assertEquals(listOf("A, B", "C & D"), ranges.map { text.text.substring(it.start, it.end) })
    }

    @Test fun flatLabelsAreNotSplitAndNeverIncludeTheSuffix() {
        val label = "A, B feat. X"
        val text = linkedCredits(id, "$label · 3:15", label, emptyList()) { _, _ -> }
        val link = text.getLinkAnnotations(0, text.length).single()
        assertEquals(label, text.text.substring(link.start, link.end))
    }

    @Test fun missingIdKeepsTheNameButDoesNotStealAnotherArtistsLink() {
        val label = "A, B, C & D"
        val mixed = listOf(credits.first().copy(id = null), credits.last())
        val text = linkedCredits(id, label, label, mixed) { _, _ -> }
        assertEquals(label, text.text)
        val link = text.getLinkAnnotations(0, text.length).single()
        assertEquals("C & D", text.text.substring(link.start, link.end))
    }
}
