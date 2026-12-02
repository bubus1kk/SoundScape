package com.soundscape.app.core.data.offline

import com.soundscape.app.core.database.SyncOperationEntity
import com.soundscape.app.core.domain.model.DiaryInput
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.domain.model.OfflineEdit
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.Visibility
import java.time.LocalDate
import java.util.UUID
import kotlin.time.Duration.Companion.minutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** Covers the local persistence representation and retry classification independently of Android. */
class OfflinePayloadTest {
    @Test fun orderedOccurrencesAndOmittedDiaryVisibilitySurviveEncoding() {
        val first = UUID.randomUUID()
        val second = UUID.randomUUID()
        val playlist = LocalContentInput.Playlist(PlaylistInput("Draft", Visibility.PRIVATE,
            listOf(second, first, second), coverPath = "users/owner/cover.png"))
        assertEquals(playlist, playlist.payload().encode().decodeLocalPayload().toDraft())
        val diary = OfflineEdit.Diary(DiaryInput("Diary", LocalDate.of(2026, 11, 29), listOf(second, first),
            photos = listOf(MediaReference("local-diary/$first")), locationName = "Fixture"))
        assertEquals(diary, diary.payload().encode().decodeLocalPayload().toEdit())
    }

    @Test fun ephemeralAndTraversalPathsAreRejectedByDurablePayloadCodec() {
        for (path in listOf("https://example.invalid/image?token=temporary", "content://gallery/path",
            "users/owner/../private.png", "users/owner/cover.png?signature=temporary")) {
            val input = LocalContentInput.Pin(photos = listOf(MediaReference(path)))
            assertThrows(IllegalArgumentException::class.java) { input.payload() }
        }
    }

    @Test fun retryAfterPreservesPreparedPayloadAndPermanentFailureHasNoWakeTime() {
        val row = SyncOperationEntity(accountId = UUID.randomUUID().toString(),
            operationKey = UUID.randomUUID().toString(), objectId = UUID.randomUUID().toString(),
            kind = "PLAYLIST", payload = OfflineEdit.Playlist(PlaylistInput("Fixture", Visibility.PRIVATE,
                listOf(UUID.randomUUID()))).payload().encode(), expectedRevision = null, status = RUNNING,
            preparedPayload = """{"visibility":"PRIVATE"}""", attemptCount = 1)
        val now = 1_000L
        val retry = row.withResult(DomainResult.Failure(DomainError.RateLimited(3.minutes)), null, now)
        assertEquals(RETRY, retry.status)
        assertEquals(now + 3.minutes.inWholeMilliseconds, retry.nextRunAt)
        assertEquals(row.preparedPayload, retry.preparedPayload)
        val rejected = row.withResult(DomainResult.Failure(DomainError.IdempotencyConflict()), null, now)
        assertEquals(REJECTED, rejected.status)
        assertEquals(0L, rejected.nextRunAt)
        assertEquals(row.operationKey, rejected.operationKey)
    }
}
