package com.soundscape.app.core.data

import com.soundscape.app.core.domain.model.AvatarChange
import com.soundscape.app.core.domain.model.ProfileEdit
import com.soundscape.app.core.network.OwnProfileDto
import com.soundscape.app.core.network.ProfileDto
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ProfileContractTest {
    @Test fun omissionAndExplicitRemovalAreDifferent() {
        val keep = ProfileEdit("Listener").toProfileDto()
        assertFalse("bio" in keep)
        assertFalse("avatarPath" in keep)
        val clear = ProfileEdit("Listener", AvatarChange.Remove, " ").toProfileDto()
        assertEquals(JsonNull, clear["bio"])
        assertEquals(JsonNull, clear["avatarPath"])
        val replace = ProfileEdit("Listener", AvatarChange.Replace("path"), " Jazz ").toProfileDto()
        assertEquals(JsonPrimitive("Jazz"), replace["bio"])
        assertEquals(JsonPrimitive("path"), replace["avatarPath"])
    }

    @Test fun snapshotSurvivesReopeningAndReadsPreviousFormat() {
        val id = UUID.randomUUID()
        val legacy = """{"id":"$id","username":"Listener","hasAvatar":true}"""
        assertNull(Json.decodeFromString(ProfileDto.serializer(), legacy).bio)
        val row = ProfileDto(id.toString(), "Listener", true, "Jazz", "version")
        val encoded = Json.encodeToString(ProfileDto.serializer(), row)
        assertEquals(row, Json.decodeFromString(ProfileDto.serializer(), encoded))
        val profile = OwnProfileDto(row.id, row.username, "USER", "path", row.bio, row.avatarVersion).toProfile(id)
        assertEquals(row.bio, profile.bio)
        assertEquals(row.avatarVersion, profile.avatarVersion)
    }
}
