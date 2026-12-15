package com.soundscape.app

import com.soundscape.app.core.domain.model.MediaImageRequest
import com.soundscape.app.core.domain.model.MediaObjectType
import com.soundscape.app.core.domain.model.MediaShareToken
import com.soundscape.app.media.PublishedCover
import com.soundscape.app.media.coverModel
import com.soundscape.app.media.validProof
import java.util.UUID
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PublishedCoverTest {
    private val playlist = MediaImageRequest(MediaObjectType.PLAYLIST, UUID(0, 1))
    private val path = "editorial/covers/${UUID(1, 2)}.webp"

    @Test fun onlyVersionedCandidatesCanEnterVerification() {
        val city = playlist.copy(objectType = MediaObjectType.PLACE)
        assertTrue(city.coverModel("editorial/capitals/v1/london-dd57bb1bfa7eed75.png") is PublishedCover)
        assertTrue(playlist.coverModel(path) is PublishedCover)
        assertNotEquals(playlist.coverModel(path), playlist.coverModel("editorial/covers/${UUID(0, 3)}.png"))
        for (invalid in listOf(null, "users/one.png", "editorial/../secret.png", "$path?token=x", "$path/")) {
            assertSame(playlist, playlist.coverModel(invalid))
        }
    }

    @Test fun protectedIdentitiesNeverEnterThePublicFetcher() {
        val protected = listOf(
            playlist.copy(shareToken = MediaShareToken("a".repeat(32))),
            playlist.copy(objectType = MediaObjectType.PROFILE),
            playlist.copy(objectType = MediaObjectType.PIN, photoId = UUID(1, 2)),
            playlist.copy(objectType = MediaObjectType.EVENT, photoId = UUID(1, 2)),
        )
        protected.forEach { assertSame(it, it.coverModel(path)) }
    }

    @Test fun offlineTrustExpiresAndRejectsClockRollback() {
        assertFalse(validProof(null, 5))
        assertFalse(validProof(10, 9))
        assertTrue(validProof(10, 3_600_009))
        assertFalse(validProof(10, 3_600_010))
    }
}
