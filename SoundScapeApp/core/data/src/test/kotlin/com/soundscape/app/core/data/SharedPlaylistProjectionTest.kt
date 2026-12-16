package com.soundscape.app.core.data

import com.soundscape.app.core.network.OpenedShareDto
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SharedPlaylistProjectionTest {
    private val playlistId = UUID(0, 1)
    private val trackA = UUID(0, 2)
    private val trackB = UUID(0, 3)

    @Test
    fun keepsServerOccurrencesIncludingRepeats() {
        val projection = dto(
            """{"description":"Ссылка","items":[
                {"trackId":"$trackA","position":3},
                {"trackId":"$trackA","position":1},
                {"trackId":"$trackB","position":2}
            ]}""",
        ).toSharedPlaylist(playlistId)
        assertEquals(playlistId, projection.id)
        assertEquals("Ссылка", projection.description)
        assertEquals(listOf(trackA, trackB, trackA), projection.trackIds)
    }

    @Test
    fun rejectsTwoEntriesWithSamePosition() {
        val response = dto(
            """{"items":[{"trackId":"$trackA","position":1},{"trackId":"$trackB","position":1}]}""",
        )
        assertThrows(IllegalArgumentException::class.java) { response.toSharedPlaylist(playlistId) }
    }

    private fun dto(payload: String) = OpenedShareDto(
        "PLAYLIST", playlistId.toString(), "Плейлист", Json.parseToJsonElement(payload).jsonObject,
    )
}
