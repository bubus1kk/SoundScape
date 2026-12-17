package com.soundscape.app.presentation.map

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.MusicPin
import com.soundscape.app.core.domain.model.MusicPinInput
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.repository.MusicPins
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.TrackMetadata
import com.soundscape.app.core.domain.repository.TrackMetadataReader
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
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

    @Test
    fun `owner and guest each read all 100 tracks in stored order in one catalog call`() = runTest {
        val ids = List(100) { UUID.randomUUID() }
        val calls = mutableListOf<List<UUID>>()
        val viewModel = pinModel({ ownPin.copy(visibility = Visibility.PUBLIC, trackIds = ids) }, catalog {
            calls += it
            DomainResult.Success(it.asReversed().map(::metadata))
        })
        val expected = DomainResult.Success(PinMusic(ids.map(::metadata)))
        assertEquals(expected, viewModel.pinMusic(MapSession(account.owner, account.identity), ownPin.id, own = true))
        session.signOut()
        assertEquals(expected, viewModel.pinMusic(MapSession(null, null), ownPin.id, own = false))
        assertEquals(listOf(ids, ids), calls)
    }

    @Test
    fun `partial metadata retains preceding and following tracks and counts missing rows`() = runTest {
        val ids = List(5) { UUID.randomUUID() }
        val viewModel = pinModel({ ownPin.copy(trackIds = ids) }, catalog {
            DomainResult.Success(listOf(metadata(it[4]), metadata(it[1]), metadata(it[3])))
        })
        val result = viewModel.pinMusic(MapSession(account.owner, account.identity), ownPin.id, own = true)
        assertEquals(DomainResult.Success(PinMusic(listOf(ids[1], ids[3], ids[4]).map(::metadata), 2)), result)
    }

    @Test
    fun `catalog rate limit all missing rows and empty links remain distinct`() = runTest {
        val scope = MapSession(account.owner, account.identity)
        val limited = DomainResult.Failure(DomainError.RateLimited())
        val viewModel = pinModel({ ownPin }, catalog { limited })
        assertEquals(limited, viewModel.pinMusic(scope, ownPin.id, own = true))
        val missing = pinModel({ ownPin }, catalog { DomainResult.Success(emptyList()) })
        assertEquals(DomainResult.Success(PinMusic(emptyList(), 1)), missing.pinMusic(scope, ownPin.id, own = true))
        val empty = pinModel({ ownPin.copy(trackIds = emptyList()) }, UnusedTracks)
        assertEquals(DomainResult.Success(PinMusic(emptyList())), empty.pinMusic(scope, ownPin.id, own = true))
    }

    @Test
    fun `foreign private and unlisted pins never reach the catalog`() = runTest {
        for (visibility in listOf(Visibility.PRIVATE, Visibility.UNLISTED)) {
            val foreign = ownPin.copy(ownerId = UUID.randomUUID(), visibility = visibility)
            val viewModel = pinModel({ foreign }, UnusedTracks)
            val scope = MapSession(account.owner, account.identity)
            for (own in listOf(true, false)) {
                assertEquals(DomainResult.Failure(DomainError.NotFound), viewModel.pinMusic(scope, foreign.id, own))
            }
        }
    }

    @Test
    fun `switching account or identity while loading music discards the result`() = runTest {
        val firstRead = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val viewModel = pinModel({ ownPin }, catalog {
            firstRead.complete(Unit)
            release.await()
            DomainResult.Success(it.map(::metadata))
        })
        val scope = MapSession(account.owner, account.identity)
        val old = async { viewModel.pinMusic(scope, ownPin.id, own = true) }
        firstRead.await()
        session.accountId.value = UUID.randomUUID()
        session.signInIdentity.value = UUID.randomUUID()
        release.complete(Unit)
        assertEquals(DomainResult.Failure(DomainError.Unauthenticated), old.await())
    }

    @Test
    fun `cancelling old selection leaves only new pin music`() = runTest {
        val second = pin(account.owner)
        val firstRead = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val viewModel = pinModel({ id -> if (id == ownPin.id) ownPin else second }, catalog {
            if (it == ownPin.trackIds) {
                firstRead.complete(Unit)
                release.await()
            }
            DomainResult.Success(it.map(::metadata))
        })
        val scope = MapSession(account.owner, account.identity)
        val old = async { viewModel.pinMusic(scope, ownPin.id, own = true) }
        firstRead.await()
        old.cancelAndJoin()
        val current = viewModel.pinMusic(scope, second.id, own = true)
        assertEquals(DomainResult.Success(PinMusic(second.trackIds.map(::metadata))), current)
    }

    private fun pinModel(read: suspend (UUID) -> MusicPin, catalog: TrackMetadataReader) =
        MapAccountViewModel(session, TestPins({ DomainResult.Success(read(it)) }) { error("Unexpected list read") },
            catalog)

    private fun metadata(id: UUID) = TrackMetadata(id, "Track ${id.toString().take(6)}", "Artist", 30_000)

    private fun catalog(read: suspend (List<UUID>) -> DomainResult<List<TrackMetadata>>) =
        object : TrackMetadataReader {
            override suspend fun read(ids: List<UUID>) = read.invoke(ids)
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

    private class TestPins(
        private val getPin: suspend (UUID) -> DomainResult<MusicPin> = { error("Unexpected pin read") },
        private val read: suspend (PageRequest) -> DomainResult<Page<MusicPin>>,
    ) : MusicPins {
        override suspend fun listMine(page: PageRequest) = read(page)
        override suspend fun get(id: UUID) = getPin(id)
        override suspend fun create(id: UUID, input: MusicPinInput) = error("Unexpected pin creation")
        override suspend fun save(mutation: MutationIdentity, input: MusicPinInput) = error("Unexpected pin save")
        override suspend fun delete(mutation: MutationIdentity) = error("Unexpected pin deletion")
    }

    private object UnusedTracks : TrackMetadataReader {
        override suspend fun read(ids: List<UUID>) = error("Unexpected track read")
    }
}
