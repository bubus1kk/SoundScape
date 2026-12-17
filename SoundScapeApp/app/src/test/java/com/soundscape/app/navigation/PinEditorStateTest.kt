package com.soundscape.app.navigation

import androidx.lifecycle.SavedStateHandle
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoPoint
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinEditorStateTest {
    private val owner = EditorSession(UUID(0, 1), UUID(0, 2))
    private val point = (GeoPoint.create(48.860614123, 2.337644567) as DomainResult.Success).value
    @Test
    fun editorRestoreKeepsCoordinatesAndRejectsADifferentAccount() {
        val handle = SavedStateHandle(mapOf("lat" to point.latitude.toString(), "lon" to point.longitude.toString()))
        assertEquals(point, handle.initialPinInput().coordinates)
        assertTrue(handle.claimPinEditor(owner))
        assertFalse(handle.claimPinEditor(EditorSession(UUID(0, 6), UUID(0, 7))))
        assertEquals(null, SavedStateHandle(mapOf("lat" to "NaN", "lon" to "4")).initialPinInput().coordinates)
    }
}
