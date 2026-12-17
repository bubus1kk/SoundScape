package com.soundscape.app.core.domain.model

import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PrivateProfileTitleTest {
    private val id = UUID.fromString("12345678-9abc-4def-8123-456789abcdef")
    private val generated = UserProfile(id, "u_123456789abc4def8123456789abcdef")
    private val email = "listener@example.com"

    @Test
    fun provisionedProfileShowsEmailOnlyAsPrivateTitle() {
        assertEquals(email, generated.privateProfileTitle(email))
        assertEquals("u_123456789abc4def8123456789abcdef", generated.displayName)
    }

    @Test
    fun generatedNameWithNoEmailUsesNeutralFallback() {
        assertNull(generated.privateProfileTitle(null))
        assertNull(generated.privateProfileTitle("  "))
    }

    @Test
    fun customNameIsNotReplacedByEmail() {
        assertEquals("u_music", generated.copy(displayName = "u_music").privateProfileTitle(email))
        assertEquals("Listener", generated.copy(displayName = "Listener").privateProfileTitle(email))
    }
}
