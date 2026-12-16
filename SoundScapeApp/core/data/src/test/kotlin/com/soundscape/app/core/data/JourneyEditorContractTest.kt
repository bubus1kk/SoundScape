package com.soundscape.app.core.data

import com.soundscape.app.core.data.offline.decodeLocalPayload
import com.soundscape.app.core.data.offline.encode
import com.soundscape.app.core.data.offline.payload
import com.soundscape.app.core.data.offline.toDraft
import com.soundscape.app.core.domain.model.JourneyInput
import com.soundscape.app.core.domain.model.JourneyRouteStatus
import com.soundscape.app.core.domain.model.JourneyStop
import com.soundscape.app.core.domain.model.JourneyStopKind
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.network.JourneyDto
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

class JourneyEditorContractTest {
    private val id = UUID.randomUUID()
    private val owner = UUID.randomUUID()
    private val mutation = MutationIdentity(owner, id, UUID.randomUUID(), 3)
    private val input = JourneyInput(
        "Route", Visibility.PRIVATE, listOf(JourneyStop(UUID.randomUUID(), JourneyStopKind.PIN),
            JourneyStop(UUID.randomUUID(), JourneyStopKind.PLACE)),
        UUID.randomUUID(), "Evening", listOf(UUID.randomUUID(), UUID.randomUUID()),
    )

    @Test fun draftPreservesDescriptionAndReplacementOrder() {
        val draft = LocalContentInput.Journey(input)
        assertEquals(draft, draft.payload().encode().decodeLocalPayload().toDraft())
    }

    @Test fun requestAndResponseKeepRevisionAndDurations() {
        val request = input.toDto(id, mutation)
        assertEquals(mutation.idempotencyKey.toString(), request.idempotencyKey)
        assertEquals(3L, request.expectedRevision)
        assertEquals(input.newTrackIds?.map(UUID::toString), request.newTrackIds)
        val response = JourneyDto(request.id, owner.toString(), request.title, request.visibility,
            request.stops.reversed(), 4, 701000, 443000, "READY", true, request.playlistId, request.description)
        val result = response.toDomain(id)
        assertEquals(input.stops, result.stops)
        assertEquals(input.playlistId, result.playlistId)
        assertEquals(input.description, result.description)
        assertEquals(701.seconds, result.route?.totalDuration)
        assertEquals(443.seconds, result.route?.inAppDuration)
        assertEquals(JourneyRouteStatus.READY, result.route?.status)
    }
}
