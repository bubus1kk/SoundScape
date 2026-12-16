package com.soundscape.app.presentation.journey

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeneratedItem
import com.soundscape.app.core.domain.model.GeneratedPlaylistDraft
import com.soundscape.app.core.domain.model.GenerationRequest
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.JourneyInput
import com.soundscape.app.core.domain.model.JourneyStop
import com.soundscape.app.core.domain.model.JourneyStopKind
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.MusicJourney
import com.soundscape.app.core.domain.model.MusicPin
import com.soundscape.app.core.domain.model.MusicPinInput
import com.soundscape.app.core.domain.model.MusicPlace
import com.soundscape.app.core.domain.model.MusicSearch
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.Playlist
import com.soundscape.app.core.domain.model.PlaylistItem
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.model.UserProfile
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.repository.ContentScope
import com.soundscape.app.core.domain.repository.GlobalSearch
import com.soundscape.app.core.domain.repository.GlobalSearchRepository
import com.soundscape.app.core.domain.repository.LocalContentDrafts
import com.soundscape.app.core.domain.repository.MusicJourneys
import com.soundscape.app.core.domain.repository.MusicPins
import com.soundscape.app.core.domain.repository.PlaceCards
import com.soundscape.app.core.domain.repository.PlaylistGenerator
import com.soundscape.app.core.domain.repository.PlaylistReader
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.SearchFacet
import com.soundscape.app.core.domain.repository.TrackCatalog
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class JourneyEditorTest {
    private val session = Session()
    private val owner = JourneyOwner(UUID.randomUUID(), UUID.randomUUID())
    private val point = (GeoPoint.create(48.8, 2.3) as DomainResult.Success).value
    private val track = Track(UUID.randomUUID(), "Music", "Artist", 120.seconds, TrackAvailability.IN_APP)
    private val places = object : PlaceCards {
        override suspend fun getPlace(id: UUID) = DomainResult.Success(MusicPlace(id, "Paris", point))
    }
    private val pins = object : MusicPins {
        override suspend fun get(id: UUID) = DomainResult.Success(MusicPin(id, owner.id, "Pin", point,
            listOf(track.id), emptyList(), Visibility.PUBLIC, 1))
        override suspend fun listMine(page: PageRequest) = error("Unexpected list")
        override suspend fun create(id: UUID, input: MusicPinInput) = error("Unexpected create")
        override suspend fun save(mutation: MutationIdentity, input: MusicPinInput) = error("Unexpected save")
        override suspend fun delete(mutation: MutationIdentity) = error("Unexpected delete")
    }
    private val catalog = object : TrackCatalog {
        override suspend fun getTrack(id: UUID) = DomainResult.Success(track)
        override suspend fun search(parameters: MusicSearch) = error("Unexpected search")
    }
    private val playlists = object : PlaylistReader {
        override suspend fun get(id: UUID) = DomainResult.Success(Playlist(id, owner.id, "Music",
            Visibility.PRIVATE, listOf(PlaylistItem(track)), 1))
    }
    private val search = object : GlobalSearchRepository {
        override val history = flowOf(emptyList<String>())
        override suspend fun rememberQuery(query: String) = error("No history write")
        override suspend fun clearHistory() = error("No history write")
        override suspend fun search(request: GlobalSearch, limit: Int, offset: Int) = error("Unexpected search")
        override suspend fun options(facet: SearchFacet) = error("Unexpected filters")
    }
    private val form = JourneyForm(title = "Route", description = "Night", stops = listOf(
        Waypoint(JourneyStop(UUID.randomUUID(), JourneyStopKind.PLACE), "Paris", point, true),
        Waypoint(JourneyStop(UUID.randomUUID(), JourneyStopKind.PIN), "Pin", point, true),
    ))
    private var request: GenerationRequest? = null
    private val generator = object : PlaylistGenerator {
        override suspend fun generate(request: GenerationRequest): DomainResult<GeneratedPlaylistDraft> {
            this@JourneyEditorTest.request = request
            return DomainResult.Success(GeneratedPlaylistDraft("Preview", "", listOf(GeneratedItem(track.id))))
        }
    }
    private val remote = Journeys()
    private val editor = JourneyEditor(session, remote, places, pins, playlists, catalog, generator,
        search, EmptyDrafts)

    init {
        session.accountId.value = owner.id
        session.signInIdentity.value = owner.identity
    }

    @Test fun generateSaveRetryReopenEditDelete() = runTest {
        val preview = editor.generate(owner, form) as DomainResult.Success
        assertEquals(form.input().stops, (request as GenerationRequest.Journey).stops)
        assertEquals(emptyList<MutationIdentity>(), remote.calls)
        val ready = form.copy(tracks = preview.value)
        assertEquals(DomainResult.Failure(DomainError.Network), editor.save(owner, ready))
        assertEquals(DomainResult.Success(form.id), editor.save(owner, ready))
        assertEquals(remote.calls.first(), remote.calls.last())
        val saved = (editor.load(owner, form.id, false) as DomainResult.Success).value
        assertEquals(form.description, saved.description)
        assertEquals(ready.tracks, saved.tracks)
        assertEquals(ready.stops, saved.stops)
        editor.save(owner, saved.copy(stops = saved.stops.reversed()))
        assertEquals(1L, remote.calls.last().expectedRevision)
        val updated = (editor.load(owner, form.id, false) as DomainResult.Success).value
        assertEquals(ready.stops.reversed(), updated.stops)
        assertEquals(DomainResult.Success(Unit), editor.delete(owner, updated))
        assertEquals(2L, remote.calls.last().expectedRevision)
    }

    @Test fun privateStopsAndChangedIdentityCannotGenerateOrWrite() = runTest {
        val privateRoute = form.copy(stops = form.stops.map { it.copy(isPublic = false) })
        assertEquals(DomainResult.Failure(DomainError.Unauthenticated), editor.generate(owner, privateRoute))
        session.use(owner.id)
        assertEquals(DomainResult.Failure(DomainError.Unauthenticated), editor.save(owner, form))
        assertEquals(DomainResult.Failure(DomainError.Unauthenticated), editor.load(owner, form.id, false))
        assertEquals(null, request)
        assertEquals(emptyList<MutationIdentity>(), remote.calls)
    }

    private class Journeys : MusicJourneys {
        val calls = mutableListOf<MutationIdentity>()
        private lateinit var saved: MusicJourney
        override suspend fun get(id: UUID) = DomainResult.Success(saved)
        override suspend fun list(scope: ContentScope, page: PageRequest) = error("Unexpected list")
        override suspend fun create(id: UUID, input: JourneyInput) = error("Unbound mutation")
        override suspend fun save(mutation: MutationIdentity, input: JourneyInput): DomainResult<MusicJourney> {
            calls.add(mutation)
            if (calls.size == 1) return DomainResult.Failure(DomainError.Network)
            saved = MusicJourney(mutation.objectId, mutation.accountId, input.title, input.visibility, input.stops,
                (mutation.expectedRevision ?: 0) + 1, input.playlistId, description = input.description)
            return DomainResult.Success(saved)
        }
        override suspend fun delete(mutation: MutationIdentity): DomainResult<Unit> {
            calls.add(mutation)
            return DomainResult.Success(Unit)
        }
    }

    private class Session : ProfileSession {
        override val accountId = MutableStateFlow<UUID?>(null)
        override val signInIdentity = MutableStateFlow<UUID?>(null)
        fun use(account: UUID?) {
            accountId.value = account
            signInIdentity.value = account?.let { UUID.randomUUID() }
        }
        override suspend fun currentUser(): DomainResult<UserProfile?> =
            DomainResult.Success(accountId.value?.let { UserProfile(it, "Test") })
        override suspend fun restore() = Unit
        override suspend fun signIn(email: String, password: String) = error("Unexpected sign-in")
        override suspend fun signOut() = use(null)
    }

    private object EmptyDrafts : LocalContentDrafts {
        override fun observe(scope: LocalAccountScope) = flowOf(emptyList<Nothing>())
        override suspend fun save(
            scope: LocalAccountScope, id: UUID, input: LocalContentInput, expectedRevision: Long?,
            basedOnServerRevision: Long?,
        ) = error("Unexpected draft save")
        override suspend fun delete(scope: LocalAccountScope, id: UUID, expectedRevision: Long) =
            error("Unexpected draft delete")
    }
}
