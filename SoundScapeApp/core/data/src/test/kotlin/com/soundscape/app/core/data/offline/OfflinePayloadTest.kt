package com.soundscape.app.core.data.offline

import com.soundscape.app.core.domain.model.DiaryInput
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.Visibility
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** Covers the local persistence representation independently of Android. */
class OfflinePayloadTest {
    @Test fun orderedOccurrencesAndOmittedDiaryVisibilitySurviveEncoding() {
        val first = UUID.randomUUID()
        val second = UUID.randomUUID()
        val playlist = LocalContentInput.Playlist(PlaylistInput("Draft", Visibility.PRIVATE,
            listOf(second, first, second), coverPath = "users/owner/cover.png"))
        assertEquals(playlist, playlist.payload().encode().decodeLocalPayload().toDraft())
        val diary = DiaryInput("Diary", LocalDate.of(2026, 11, 29), listOf(second, first),
            photos = listOf(MediaReference("local-diary/$first")), locationName = "Fixture")
        assertEquals(diary, (diary.payload().encode().decodeLocalPayload() as LocalContentPayload.Diary).input())
    }

    @Test fun ephemeralAndTraversalPathsAreRejectedByDurablePayloadCodec() {
        for (path in listOf("https://example.invalid/image?token=temporary", "content://gallery/path",
            "users/owner/../private.png", "users/owner/cover.png?signature=temporary")) {
            val input = LocalContentInput.Pin(photos = listOf(MediaReference(path)))
            assertThrows(IllegalArgumentException::class.java) { input.payload() }
        }
    }
}
