package com.soundscape.app.navigation

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.soundscape.app.core.domain.model.CopiedPlaylist
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.domain.model.MediaShareToken
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.Playlist
import com.soundscape.app.core.domain.model.PlaylistItem
import com.soundscape.app.core.domain.model.ProfileEdit
import com.soundscape.app.core.domain.model.PublicProfile
import com.soundscape.app.core.domain.model.ShareKind
import com.soundscape.app.core.domain.model.ShareLookup
import com.soundscape.app.core.domain.model.ShareTarget
import com.soundscape.app.core.domain.model.SharedPlaylist
import com.soundscape.app.core.domain.model.SocialKind
import com.soundscape.app.core.domain.model.SocialState
import com.soundscape.app.core.domain.model.SocialTarget
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.model.UserProfile
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.repository.PlaylistRead
import com.soundscape.app.core.domain.repository.PlaylistReader
import com.soundscape.app.core.domain.repository.ProfileRepository
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.ShareRepository
import com.soundscape.app.core.domain.repository.SocialRepository
import com.soundscape.app.core.domain.repository.TrackMetadata
import com.soundscape.app.core.domain.repository.TrackMetadataReader
import java.time.Instant
import java.util.UUID
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistViewerSessionTest {
    private val playlistId = UUID(0, 1)
    private val first = UUID(0, 2)
    private val second = UUID(0, 3)

    @Test
    fun lateResultsNeverCrossAccountsLogoutOrNewSignInForSameAccount() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val session = Session()
        val reader = Reader()
        session.use(first)
        val model = model(session, reader)
        try {
            runCurrent()
            reader.complete(content(first, "Первая сессия"))
            runCurrent()
            assertEquals("Первая сессия", model.title)
            model.refresh(requireNotNull(model.state.value.account))
            runCurrent()
            session.use(second)
            runCurrent()
            assertNull(model.title)
            reader.complete(content(first, "Запоздалый результат A"))
            reader.complete(content(second, "Аккаунт B"))
            runCurrent()
            assertEquals("Аккаунт B", model.title)

            model.refresh(requireNotNull(model.state.value.account))
            runCurrent()
            session.use(second)
            runCurrent()
            reader.complete(content(second, "Старый вход B"))
            runCurrent()
            assertNull(model.title)
            reader.complete(content(second, "Новый вход B"))
            runCurrent()
            assertEquals("Новый вход B", model.title)

            session.use(null)
            runCurrent()
            reader.complete(content(second, "Приватный B"))
            runCurrent()
            assertNull(model.title)
            assertTrue(model.state.value.viewer.inaccessible)
            assertTrue(reader.readIds.isNotEmpty())
            assertTrue(reader.readIds.all { it == playlistId })
        } finally {
            model.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun retainedTransportFailureKeepsContentAndAccessRevocationClearsIt() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val session = Session()
        val reader = Reader()
        session.use(first)
        val model = model(session, reader)
        try {
            runCurrent()
            reader.complete(content(first, "Кеш"))
            runCurrent()
            val account = requireNotNull(model.state.value.account)
            model.refresh(account)
            runCurrent()
            assertTrue(model.state.value.viewer.loading)
            assertEquals("Кеш", model.title)
            reader.complete(PlaylistRead(content(first, "Кеш").result, DomainResult.Failure(DomainError.Timeout)))
            runCurrent()
            assertEquals(DomainError.Timeout, model.state.value.viewer.failure)
            assertFalse(model.state.value.viewer.loading)
            assertEquals("Кеш", model.title)

            model.refresh(account)
            runCurrent()
            reader.complete(PlaylistRead(DomainResult.Failure(DomainError.NotFound)))
            runCurrent()
            assertTrue(model.state.value.viewer.inaccessible)
            assertNull(model.title)
        } finally {
            model.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun shareProjectionIsRevalidatedAndOnlyAddsCatalogMetadataAvailableByUuid() = runTest {
        val proof = MediaShareToken("test-token".repeat(4))
        val firstTrack = UUID(0, 5)
        val laterTrack = UUID(0, 6)
        var revoked = false
        val shares = object : ShareRepository by UnusedShares {
            override suspend fun openPlaylist(id: UUID, token: MediaShareToken): DomainResult<SharedPlaylist> {
                assertEquals(playlistId, id)
                assertEquals(proof, token)
                return if (revoked) DomainResult.Failure(DomainError.NotFound) else DomainResult.Success(
                    SharedPlaylist(id, "Скрытый плейлист", null, listOf(firstTrack, laterTrack, firstTrack)),
                )
            }
        }
        val metadata = object : TrackMetadataReader {
            override suspend fun read(ids: List<UUID>): DomainResult<List<TrackMetadata>> {
                assertEquals(listOf(firstTrack, laterTrack), ids)
                return DomainResult.Success(ids.reversed().map { TrackMetadata(it, "Catalog $it", null, 1000L) })
            }
        }
        val loader = PlaylistViewerLoader(Reader(), UnusedProfiles, shares, metadata)
        val shared = requireNotNull(loader.readShared(playlistId, proof).content)
        assertEquals(listOf(firstTrack, laterTrack, firstTrack), shared.occurrences.map { it.id })
        assertTrue(shared.playable.isEmpty())
        assertNull(shared.author)
        assertTrue(loader.readShared(playlistId, null).inaccessible)
        revoked = true
        val denied = loader.readShared(playlistId, proof)
        assertNull(denied.content)
        assertTrue(denied.inaccessible)
    }

    @Test
    fun savedLinkAndLikeUpdateIndependentlyAndCopyHasItsOwnUuid() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val session = Session()
        val reader = Reader()
        val social = RecordedSocial()
        session.use(first)
        val model = model(session, reader, social)
        try {
            runCurrent()
            reader.complete(PlaylistRead(DomainResult.Success(
                Playlist(playlistId, second, "Общий список", Visibility.PUBLIC, emptyList(), 2, isEditorial = true),
            )))
            runCurrent()
            val account = requireNotNull(model.state.value.account)
            val saved = SocialTarget(SocialKind.SAVED_PLAYLIST, playlistId)
            val liked = SocialTarget(SocialKind.PLAYLIST_LIKE, playlistId)
            model.readSocial(account, saved)
            model.readSocial(account, liked)
            runCurrent()
            model.toggleSocial(account, saved)
            model.toggleSocial(account, liked)
            model.copy(account)
            runCurrent()
            assertEquals(listOf(saved, liked), social.mutations)
            assertEquals(true, model.state.value.social[saved])
            assertEquals(false, model.state.value.social[liked])
            val copy = requireNotNull(social.copy)
            assertEquals(playlistId, copy.sourceId)
            assertFalse(playlistId == copy.playlist.id)
            assertEquals(first, copy.playlist.ownerId)
        } finally {
            model.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun publicProfileOpensViewerByPlaylistIdAndKeepsPinRoute() {
        assertEquals("playlist/$playlistId?origin=${AppDestination.Library.route}",
            ProfileNavigation.material(second, playlistId, true))
        assertEquals("profile/public/$second/pin/$playlistId", ProfileNavigation.material(second, playlistId, false))
    }

    @Test
    fun publicPlaylistChecksViewerRoleAndRevokesAccessOnReturn() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val session = Session()
        val reader = Reader()
        val profiles = object : ProfileRepository by UnusedProfiles {
            override suspend fun public(id: UUID): DomainResult<PublicProfile> {
                assertEquals(second, id)
                return DomainResult.Success(PublicProfile(UserProfile(id, "Автор"), emptyList(), emptyList()))
            }
        }
        val social = RecordedSocial()
        val model = model(session, reader, social, profiles)
        val track = Track(UUID(0, 7), "Композиция", "Группа", 10.seconds, TrackAvailability.IN_APP)
        val list = Playlist(playlistId, second, "Из каталога", Visibility.PUBLIC, listOf(PlaylistItem(track)),
            1, description = "Описание", coverPath = "cover.jpg")
        try {
            for (viewer in listOf(null, first, second)) {
                session.use(viewer)
                runCurrent()
                reader.complete(PlaylistRead(DomainResult.Success(list)))
                runCurrent()
                val account = requireNotNull(model.state.value.account)
                val content = requireNotNull(model.currentPlaylist(account))
                assertEquals(viewer == second, content.canEdit(viewer))
                assertEquals(list.description, content.description)
                assertEquals(list.coverPath, content.coverPath)
                assertEquals(track.id, content.occurrences.single().id)
                if (viewer != second) assertEquals("Автор", content.author)
                model.refreshOnResume(account)
                runCurrent()
                reader.complete(PlaylistRead(DomainResult.Failure(DomainError.NotFound)))
                runCurrent()
                assertNull(model.currentPlaylist(account))
                assertTrue(model.state.value.viewer.inaccessible)
            }
            assertTrue(reader.readIds.all { it == playlistId })
        } finally {
            model.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    private fun model(
        session: Session, reader: Reader, social: SocialRepository = UnusedSocial,
        profiles: ProfileRepository = UnusedProfiles,
    ) = PlaylistViewerViewModel(
        SavedStateHandle(mapOf("playlistId" to playlistId.toString())),
        session, PlaylistViewerLoader(reader, profiles, UnusedShares, UnusedMetadata), social,
        PlaylistLinkStore(),
    )

    private fun content(owner: UUID, title: String): PlaylistRead = PlaylistRead(DomainResult.Success(
        Playlist(playlistId, owner, title, Visibility.PRIVATE, emptyList(), 1),
    ))

    private object UnusedMetadata : TrackMetadataReader {
        override suspend fun read(ids: List<UUID>) = error("Unexpected catalog read")
    }

    private inner class RecordedSocial : SocialRepository by UnusedSocial {
        val mutations = mutableListOf<SocialTarget>()
        var copy: CopiedPlaylist? = null
        override suspend fun read(target: SocialTarget) = DomainResult.Success(SocialState(false))
        override suspend fun set(target: SocialTarget, active: Boolean): DomainResult<SocialState> {
            mutations += target
            return if (target.kind == SocialKind.SAVED_PLAYLIST) DomainResult.Success(SocialState(active))
            else DomainResult.Failure(DomainError.Server)
        }
        override suspend fun copyPlaylist(
            sourceId: UUID, copyId: UUID, idempotencyKey: UUID,
        ): DomainResult<CopiedPlaylist> {
            val playlist = Playlist(copyId, first, "Независимая копия", Visibility.PRIVATE, emptyList(), 1)
            return DomainResult.Success(CopiedPlaylist(sourceId, playlist).also { copy = it })
        }
    }

    private val PlaylistViewerViewModel.title get() = state.value.viewer.content?.title

    private class Reader : PlaylistReader {
        private val waits = ArrayDeque<Continuation<PlaylistRead>>()
        val readIds = mutableListOf<UUID>()
        override suspend fun get(id: UUID): DomainResult<Playlist> = error("Expected read provenance")
        override suspend fun read(id: UUID): PlaylistRead = suspendCoroutine {
            readIds += id
            waits.addLast(it)
        }
        fun complete(response: PlaylistRead) = waits.removeFirst().resume(response)
    }

    private class Session : ProfileSession {
        override val accountId = MutableStateFlow<UUID?>(null)
        override val signInIdentity = MutableStateFlow<UUID?>(null)
        fun use(account: UUID?) {
            accountId.value = account
            signInIdentity.value = account?.let { UUID.randomUUID() }
        }
        override suspend fun signIn(email: String, password: String) = error("Unexpected sign-in")
        override suspend fun currentUser() = DomainResult.Success(null)
        override suspend fun restore() = Unit
        override suspend fun signOut() = use(null)
    }

    private object UnusedProfiles : ProfileRepository {
        override val offline = flowOf(false)
        override suspend fun own(id: UUID) = error("Unexpected private profile")
        override suspend fun public(id: UUID) = error("Unexpected public profile")
        override suspend fun cachedOwn(id: UUID) = null
        override suspend fun cachedPublic(id: UUID) = null
        override suspend fun save(id: UUID, edit: ProfileEdit, image: MediaReference?) = error("Unexpected rename")
        override suspend fun publicMaterial(owner: UUID, id: UUID, playlist: Boolean) = error("Unexpected material")
        override fun isOffline() = false
    }

    private object UnusedSocial : SocialRepository {
        override suspend fun read(target: SocialTarget) = error("Unexpected social read")
        override suspend fun set(target: SocialTarget, active: Boolean) = error("Unexpected social write")
        override suspend fun favorites(page: PageRequest) = error("Unexpected favorites")
        override suspend fun savedPlaylists(page: PageRequest) = error("Unexpected saves")
        override suspend fun copyPlaylist(sourceId: UUID, copyId: UUID, idempotencyKey: UUID) = error("Unexpected copy")
        override suspend fun publicCollection(profileId: UUID, kind: ShareKind, page: PageRequest) =
            error("Unexpected collection")
    }

    private object UnusedShares : ShareRepository {
        override suspend fun create(target: ShareTarget, expiresAt: Instant?) = error("Unexpected share creation")
        override suspend fun revoke(shareId: UUID) = error("Unexpected share revocation")
        override suspend fun open(lookup: ShareLookup) = error("Unexpected share read")
    }
}
