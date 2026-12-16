package com.soundscape.app.presentation.generation

import android.os.Bundle
import androidx.lifecycle.SavedStateHandle
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.repository.SearchCategory
import com.soundscape.app.core.domain.repository.SearchHit
import com.soundscape.app.core.domain.repository.SearchOption
import com.soundscape.app.core.domain.repository.SearchPlaceKind
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SavedWorkshopStateTest {
    private val saved = SavedStateHandle()
    private val state = SavedWorkshopState(saved)

    @Test fun restoreMixedRouteAndDraftAfterRecreatingHandle() {
        val pin = stop("Pin", SearchPlaceKind.PIN)
        val form = GenerationForm(GenerationMode.JOURNEY, "Quick", "Advanced", "City", pin,
            listOf(stop("City", SearchPlaceKind.PLACE), pin), 20, SearchOption(9, "Rock"),
            SearchOption(6, "Calm"), true)
        val tracks = listOf(EditableTrack(UUID.randomUUID(), "First", TrackAvailability.IN_APP),
            EditableTrack(UUID.randomUUID(), null, TrackAvailability.EXTERNAL_ONLY), EditableTrack(UUID.randomUUID()))
        val draft = WorkshopDraft(UUID.randomUUID(), UUID.randomUUID(), "List", "Description", tracks,
            listOf("Partial"), Visibility.UNLISTED, "Route", uncertain = true, revision = 4, confirmed = true)
        state.form = form
        state.draft = draft
        val restored = SavedWorkshopState(SavedStateHandle(mapOf(
            "form" to Bundle(requireNotNull(saved.get<Bundle>("form"))),
            "draft" to Bundle(requireNotNull(saved.get<Bundle>("draft"))),
        )))
        assertEquals(form, restored.form)
        assertEquals(form.request(), restored.form.request())
        assertEquals(draft, restored.draft)
        restored.draft = null
        assertNull(restored.draft)
        assertEquals(form, restored.form)
    }

    @Test fun legacyStateDefaultsToPublicPlaceAndNewDraftHasNoRevision() {
        assertEquals(GenerationForm(), state.form)
        assertNull(state.draft)
        val place = stop("Lake", SearchPlaceKind.PLACE)
        val form = GenerationForm(mode = GenerationMode.PLACE, place = place, stops = listOf(place))
        state.form = form
        saved.get<Bundle>("form")?.remove("stopPins")
        assertEquals(form, state.form)
        val draft = WorkshopDraft(UUID.randomUUID(), UUID.randomUUID(), "Mix", "", emptyList(), emptyList())
        state.draft = draft
        assertEquals(draft, state.draft)
    }

    private fun stop(title: String, kind: SearchPlaceKind) =
        SearchHit(SearchCategory.PLACE, UUID.randomUUID(), title, null, null, null, kind)
}
