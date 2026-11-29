package com.soundscape.app.core.data

import com.soundscape.app.core.data.LocalNetworkDataTest.Client
import com.soundscape.app.core.data.LocalNetworkDataTest.Companion.success
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.GeneratedPlaylistDraft
import com.soundscape.app.core.domain.model.GenerationOptions
import com.soundscape.app.core.domain.model.GenerationRequest
import com.soundscape.app.core.domain.model.GenerationResultIssue
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.JourneyStop
import com.soundscape.app.core.domain.model.JourneyStopKind
import com.soundscape.app.core.domain.model.MusicPinInput
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.repository.ContentScope
import com.soundscape.app.core.domain.usecase.GeneratePlaylistUseCase
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Domain through real Edge and Postgres, with synthetic responses only at provider HTTP. */
class LocalGenerationCloseTest {
    @Test fun allModesReturnOrderedUnsavedCatalogPreviews() = runBlocking {
        val fixture = CloseFixture()
        val client = fixture.client("generator")
        val id = client.accountId()
        val pin = client.pin(id, Visibility.PUBLIC)
        val useCase = client.generate()
        val options = GenerationOptions(count = 3, onlyInApp = true, genreIds = listOf(CLOSE_GENRE))
        val prompt = "Closure Fixture"
        val modes = listOf(
            GenerationRequest.Quick(prompt, options),
            GenerationRequest.Advanced(prompt, options),
            GenerationRequest.Place(placeId = closeCity, prompt = prompt, options = options),
            GenerationRequest.Place(musicPinId = pin, prompt = prompt, options = options),
            GenerationRequest.Journey(
                stops = listOf(JourneyStop(closeCity, JourneyStopKind.PLACE), JourneyStop(pin, JourneyStopKind.PIN)),
                options = options,
            ),
        )
        val before = client.playlists.list(ContentScope.MINE, PageRequest()).success().items
        val drafts = modes.map { useCase(it).success().also(::assertDraft) }
        assertEquals(before, client.playlists.list(ContentScope.MINE, PageRequest()).success().items)

        val draft = drafts.last()
        val selected = draft.items.map { it.trackId }
        val saved = client.playlists.save(
            MutationIdentity(id, UUID.randomUUID(), UUID.randomUUID()),
            PlaylistInput(draft.title, Visibility.PRIVATE, selected, description = draft.description),
        ).success()
        assertEquals(selected, client.playlists.get(saved.id).success().items.map { it.track.id })
    }

    @Test fun rejectsPrivatePlaceNoCandidatesAndInvalidProviderResult() = runBlocking {
        val client = CloseFixture().client("other")
        val useCase = client.generate()
        val options = GenerationOptions(count = 3, onlyInApp = true, genreIds = listOf(CLOSE_GENRE))
        val pin = client.pin(client.accountId(), Visibility.PRIVATE)
        val denied = useCase(GenerationRequest.Place(musicPinId = pin, options = options)).failure()
        assertTrue(denied is DomainError.Validation)
        val empty = useCase(GenerationRequest.Advanced("Closure Fixture", options.copy(genreIds = listOf(30101))))
        assertEquals(DomainError.NoCandidates, empty.failure())
        val invalid = useCase(GenerationRequest.Quick("Closure Fixture invalid result", options))
        assertEquals(DomainError.InvalidGeneration(GenerationResultIssue.SERVER_REJECTED), invalid.failure())
    }

    private fun assertDraft(draft: GeneratedPlaylistDraft) {
        assertEquals("Closure Fixture Mix", draft.title)
        assertEquals(2, draft.items.size)
        assertEquals(2, draft.items.map { it.trackId }.distinct().size)
        assertTrue(draft.items.all { it.trackId in closeTracks.take(10) })
        assertTrue(draft.items.all { it.availability == TrackAvailability.IN_APP && !it.reason.isNullOrBlank() })
        assertTrue(draft.warnings.isNotEmpty())
    }

    private fun Client.generate() =
        GeneratePlaylistUseCase(account, RemotePlaylistGeneration(generation, remote, session))

    private suspend fun Client.pin(owner: UUID, visibility: Visibility): UUID {
        val title = if (visibility == Visibility.PUBLIC) "Closure Fixture public pin" else "Close private pin"
        val input = MusicPinInput(title, GeoPoint.create(52.5, 13.4).success(), closeTracks.take(2), visibility)
        return pins.save(MutationIdentity(owner, UUID.randomUUID(), UUID.randomUUID()), input).success().id
    }
}
