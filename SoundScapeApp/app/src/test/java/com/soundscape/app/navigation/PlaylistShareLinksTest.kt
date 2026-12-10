package com.soundscape.app.navigation

import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class PlaylistShareLinksTest {
    private val id = UUID.fromString("2ba4fc9e-2ba4-5117-b3c7-89f4b3724477")
    private val proof = "ss03-local-fixture-token-" + "0".repeat(12)
    private val path = "/share/PLAYLIST/$id"

    @Test
    fun keepsProofOutOfNavigationAndConsumesItExactlyOnce() {
        val link = requireNotNull(parsePlaylistLink("https://example.invalid/functions/v1/v1-open-share$path#$proof"))
        val store = PlaylistLinkStore()
        val request = store.store(link)
        val route = playlistViewerRoute(request.id, AppDestination.Music.route, request.key)
        assertEquals(id, link.id)
        assertEquals(proof, link.proof.value)
        assertFalse(proof in route)
        assertFalse(proof in link.toString())
        assertEquals(link, store.take(request.key))
        assertNull(store.take(request.key))
    }

    @Test
    fun refusesOtherObjectKindsMissingTokensAndMalformedLinks() {
        assertNull(parsePlaylistLink(path))
        assertNull(parsePlaylistLink("$path#short"))
        assertNull(parsePlaylistLink("$path?token=$proof"))
        assertNull(parsePlaylistLink("http://example.invalid$path#$proof"))
        assertNull(parsePlaylistLink("//example.invalid$path#$proof"))
        assertNull(parsePlaylistLink("/share/JOURNEY/$id#$proof"))
    }
}
