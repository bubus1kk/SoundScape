package com.soundscape.app.presentation.map

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.MusicPin
import com.soundscape.app.core.domain.model.MusicPinInput
import com.soundscape.app.core.domain.model.MusicSearch
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.repository.MusicPins
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.TrackCatalog
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MapAccountViewModelTest {
    private val account = MapAccount(UUID.randomUUID(), UUID.randomUUID())
    private val session = TestSession(account)
    private val ownPin = pin(account.owner)

    @Test
    fun `guest cannot read marks from a previous session`() = runTest {
        session.signOut()
        val viewModel = MapAccountViewModel(session, TestPins { error("Unexpected read") }, UnusedTracks)
        assertEquals(MapPlacesState(), viewModel.load(account))
    }

    @Test
    fun `changing sign in identity discards in flight marks even for the same account`() = runTest {
        val requested = CompletableDeferred<Unit>()
        val response = CompletableDeferred<DomainResult<Page<MusicPin>>>()
        val viewModel = MapAccountViewModel(session, TestPins {
            requested.complete(Unit)
            response.await()
        }, UnusedTracks)
        val old = async { viewModel.load(account) }
        requested.await()
        session.signInIdentity.value = UUID.randomUUID()
        response.complete(DomainResult.Success(Page(listOf(ownPin), false)))
        assertEquals(MapPlacesState(), old.await())
        val current = viewModel.load(MapAccount(account.owner, checkNotNull(session.signInIdentity.value)))
        assertEquals(listOf(ownPin.id), current.places.map { it.id })
    }

    @Test
    fun `foreign pin on a later page invalidates the entire result`() = runTest {
        val foreign = pin(UUID.randomUUID())
        val viewModel = MapAccountViewModel(session, TestPins { page ->
            if (page.offset == 0) DomainResult.Success(Page(listOf(ownPin), true))
            else DomainResult.Success(Page(listOf(foreign), false))
        }, UnusedTracks)
        val result = viewModel.load(account)
        assertTrue(result.places.isEmpty())
        assertEquals(DomainError.Forbidden, result.error)
    }

    private fun pin(owner: UUID): MusicPin = MusicPin(
        id = UUID.randomUUID(), ownerId = owner, title = "My place",
        coordinates = (GeoPoint.create(10.0, 10.0) as DomainResult.Success).value,
        trackIds = listOf(UUID.randomUUID()), photos = emptyList(), visibility = Visibility.PRIVATE, revision = 1,
    )

    private class TestSession(account: MapAccount) : ProfileSession {
        override val accountId = MutableStateFlow<UUID?>(account.owner)
        override val signInIdentity = MutableStateFlow<UUID?>(account.identity)
        override suspend fun currentUser() = error("Unexpected profile read")
        override suspend fun signIn(email: String, password: String) = error("Unexpected sign in")
        override suspend fun restore() = Unit
        override suspend fun signOut() {
            accountId.value = null
            signInIdentity.value = null
        }
    }

    private class TestPins(private val read: suspend (PageRequest) -> DomainResult<Page<MusicPin>>) : MusicPins {
        override suspend fun listMine(page: PageRequest) = read(page)
        override suspend fun get(id: UUID) = error("Unexpected pin read")
        override suspend fun create(id: UUID, input: MusicPinInput) = error("Unexpected pin creation")
        override suspend fun save(mutation: MutationIdentity, input: MusicPinInput) = error("Unexpected pin save")
        override suspend fun delete(mutation: MutationIdentity) = error("Unexpected pin deletion")
    }

    private object UnusedTracks : TrackCatalog {
        override suspend fun search(parameters: MusicSearch) = error("Unexpected track search")
        override suspend fun getTrack(id: UUID) = error("Unexpected track read")
    }
}
