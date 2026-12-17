package com.soundscape.app.navigation

import androidx.lifecycle.SavedStateHandle
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoordinatePickerNavigationTest {
    @Test
    fun cancelLeavesNoResultAndConfirmationCanBeConsumedOnlyOnce() {
        val caller = SavedStateHandle()
        val point = (GeoPoint.create(48.860642178, 2.337642961) as DomainResult.Success).value

        assertNull(caller.takePickerResult())
        caller.publishPickerResult(point)
        assertEquals(point, caller.takePickerResult())
        assertNull(caller.takePickerResult())
    }

    @Test
    fun invalidSavedPayloadIsRejected() {
        assertNull(decodePickerResult(doubleArrayOf(90.01, 2.337642961)))
        assertNull(decodePickerResult(doubleArrayOf(48.860642178)))
    }
}
