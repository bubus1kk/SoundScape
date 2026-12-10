package com.soundscape.app.navigation

import androidx.lifecycle.viewModelScope
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.JourneyInput
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.MusicJourney
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.PlaylistSummary
import com.soundscape.app.core.domain.model.SavedPlaylistLink
import com.soundscape.app.core.domain.model.ShareKind
import com.soundscape.app.core.domain.model.SocialTarget
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.UserProfile
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.repository.ContentScope
import com.soundscape.app.core.domain.repository.LocalContentDrafts
import com.soundscape.app.core.domain.repository.MusicJourneys
import com.soundscape.app.core.domain.repository.PlaylistLibrary
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.SocialRepository
import com.soundscape.app.presentation.library.LibrarySource
import java.util.UUID
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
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
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LibrarySessionTest {
    @Test
    fun logoutAccountSwitchAndNewSignInRejectOldPlaylistResults() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val session = Session()
        val playlistRequests = PlaylistRequests()
        val model = LibraryViewModel(session, playlistRequests, EmptySocial, EmptyJourneys, EmptyDrafts)
        try {
            val first = UUID.randomUUID()
            session.use(first)
            runCurrent()
            playlistRequests.complete(first, "Первая сессия")
            runCurrent()
            assertEquals(listOf("Первая сессия"), model.playlistTitles())

            model.refresh(requireNotNull(model.state.value.owner), LibrarySource.Own)
            runCurrent()
            session.use(null)
            runCurrent()
            assertNull(model.state.value.owner)
            assertEquals(emptyList<String>(), model.playlistTitles())

            val second = UUID.randomUUID()
            session.use(second)
            runCurrent()
            playlistRequests.complete(first, "Запоздалый результат после выхода")
            playlistRequests.complete(second, "Другой аккаунт")
            runCurrent()
            assertEquals(listOf("Другой аккаунт"), model.playlistTitles())

            model.refresh(requireNotNull(model.state.value.owner), LibrarySource.Own)
            runCurrent()
            session.use(second)
            runCurrent()
            playlistRequests.complete(second, "Запоздалый результат предыдущего входа")
            runCurrent()
            assertEquals(emptyList<String>(), model.playlistTitles())
            playlistRequests.complete(second, "Повторный вход")
            runCurrent()
            assertEquals(listOf("Повторный вход"), model.playlistTitles())
        } finally {
            model.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    private fun LibraryViewModel.playlistTitles() = state.value.page(LibrarySource.Own).items.map { it.title }

    private class Session : ProfileSession {
        override val accountId = MutableStateFlow<UUID?>(null)
        override val signInIdentity = MutableStateFlow<UUID?>(null)
        fun use(account: UUID?) {
            accountId.value = account
            signInIdentity.value = account?.let { UUID.randomUUID() }
        }
        override suspend fun currentUser(): DomainResult<UserProfile?> = DomainResult.Success(null)
        override suspend fun restore() = Unit
        override suspend fun signIn(email: String, password: String) = error("Unexpected sign-in")
        override suspend fun signOut() = use(null)
    }

    private class PlaylistRequests : PlaylistLibrary {
        private val responses = ArrayDeque<Continuation<DomainResult<Page<PlaylistSummary>>>>()
        override suspend fun list(scope: ContentScope, page: PageRequest): DomainResult<Page<PlaylistSummary>> =
            suspendCoroutine { responses.addLast(it) }

        fun complete(account: UUID, title: String) {
            val playlist = PlaylistSummary(UUID.randomUUID(), account, title, Visibility.PRIVATE, 1, false)
            responses.removeFirst().resume(DomainResult.Success(Page(listOf(playlist), false)))
        }
        override suspend fun get(id: UUID) = error("Unexpected playlist detail")
        override suspend fun create(id: UUID, input: PlaylistInput) = error("Unexpected playlist create")
        override suspend fun update(id: UUID, expectedRevision: Long, input: PlaylistInput) = error("Unexpected update")
        override suspend fun save(mutation: MutationIdentity, input: PlaylistInput) = error("Unexpected save")
        override suspend fun delete(mutation: MutationIdentity) = error("Unexpected delete")
    }

    private object EmptySocial : SocialRepository {
        override suspend fun read(target: SocialTarget) = error("Unexpected social read")
        override suspend fun set(target: SocialTarget, active: Boolean) = error("Unexpected social update")
        override suspend fun favorites(page: PageRequest) = DomainResult.Success(Page(emptyList<Track>(), false))
        override suspend fun savedPlaylists(page: PageRequest) =
            DomainResult.Success(Page(emptyList<SavedPlaylistLink>(), false))
        override suspend fun copyPlaylist(sourceId: UUID, copyId: UUID, idempotencyKey: UUID) = error("Unexpected copy")
        override suspend fun publicCollection(profileId: UUID, kind: ShareKind, page: PageRequest) =
            error("Unexpected public collection")
    }

    private object EmptyJourneys : MusicJourneys {
        override suspend fun get(id: UUID) = error("Unexpected journey")
        override suspend fun list(scope: ContentScope, page: PageRequest) =
            DomainResult.Success(Page(emptyList<MusicJourney>(), false))
        override suspend fun create(id: UUID, input: JourneyInput) = error("Unexpected journey create")
        override suspend fun save(mutation: MutationIdentity, input: JourneyInput) = error("Unexpected journey save")
        override suspend fun delete(mutation: MutationIdentity) = error("Unexpected journey delete")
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
