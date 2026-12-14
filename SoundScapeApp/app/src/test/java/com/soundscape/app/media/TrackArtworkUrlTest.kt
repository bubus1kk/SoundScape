package com.soundscape.app.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackArtworkUrlTest {
    private val url = "https://val003.open-audio-validator.com/content/QmTrackCid/480x480.jpg"

    @Test fun allowsAudiusSquareArtwork() {
        assertEquals(url, verifiedArtworkUrl(url))
        val small = url.replace("480x480.jpg", "150x150.webp")
        assertEquals(small, verifiedArtworkUrl(small))
    }

    @Test fun rejectsNonArtworkAndUntrustedHosts() {
        listOf(
            null,
            "http" + url.removePrefix("https"),
            url.replace("val003.open-audio-validator.com", "127.0.0.1"),
            url.replace(".com", ".com.example"),
            url.replace("val003", "user@val003"),
            url.replace(".com", ".com:443"),
            url.replace(".jpg", ".mp3"),
            url.replace("/content/", "/other/"),
            "$url?next=https://example.com",
            "$url#fragment",
        ).forEach { assertNull(it.orEmpty(), verifiedArtworkUrl(it)) }
    }
}
