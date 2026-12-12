package com.soundscape.app.playback

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.ShareKind
import com.soundscape.app.core.domain.model.SocialKind
import com.soundscape.app.core.domain.model.SocialState
import com.soundscape.app.core.domain.model.SocialTarget
import com.soundscape.app.core.domain.model.UserProfile
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.SocialRepository
import com.soundscape.app.presentation.haptics.HapticEffect
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeFavoriteViewModelTest {
    @Test
    fun usesFavoriteAndDisplaysOnlyConfirmedServerState() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val profile = Session()
            val social = Social()
            val pulses = mutableListOf<HapticEffect>()
            val model = HomeFavoriteViewModel(profile, social) { pulses += it }
            val key = profile.key()
            model.select(key)
            runCurrent()
            assertEquals(false, model.state.value.active)
            assertEquals(emptyList<HapticEffect>(), pulses)
            model.toggle(key)
            runCurrent()
            assertEquals(SocialTarget(SocialKind.FAVORITE, key.track) to true, social.write)
            assertEquals(false, model.state.value.active)
            social.result.complete(DomainResult.Success(SocialState(true)))
            runCurrent()
            assertEquals(true, model.state.value.active)
            assertEquals(listOf(HapticEffect.Light), pulses)
            social.result = CompletableDeferred()
            model.toggle(key)
            runCurrent()
            social.result.complete(DomainResult.Failure(DomainError.Server))
            runCurrent()
            assertEquals(true, model.state.value.active)
            assertFalse(model.state.value.loading)
            social.result = CompletableDeferred(DomainResult.Success(SocialState(false)))
            model.toggle(key)
            runCurrent()
            assertEquals(false, model.state.value.active)
            assertEquals(listOf(HapticEffect.Light), pulses)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun sameAccountNewSignInIgnoresThePreviousWrite() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val profile = Session()
            val social = Social()
            val model = HomeFavoriteViewModel(profile, social)
            val old = profile.key()
            model.select(old)
            runCurrent()
            model.toggle(old)
            runCurrent()
            profile.signInIdentity.value = UUID.randomUUID()
            social.result.complete(DomainResult.Success(SocialState(true)))
            runCurrent()
            val current = profile.key(old.track)
            model.select(current)
            runCurrent()
            assertEquals(HomeFavorite(current, active = false), model.state.value)
        } finally {
            Dispatchers.resetMain()
        }
    }

    private class Session : ProfileSession {
        override val accountId = MutableStateFlow<UUID?>(UUID.randomUUID())
        override val signInIdentity = MutableStateFlow<UUID?>(UUID.randomUUID())
        override suspend fun currentUser(): DomainResult<UserProfile?> = DomainResult.Success(null)
        override suspend fun signIn(email: String, password: String) = error("Unexpected sign-in")
        override suspend fun restore() = Unit
        override suspend fun signOut() = Unit
        fun key(track: UUID = UUID.randomUUID()) =
            HomeFavoriteKey(requireNotNull(accountId.value), requireNotNull(signInIdentity.value), track)
    }

    private class Social : SocialRepository {
        var result = CompletableDeferred<DomainResult<SocialState>>()
        var write: Pair<SocialTarget, Boolean>? = null
        override suspend fun read(target: SocialTarget) = DomainResult.Success(SocialState(false))
        override suspend fun set(target: SocialTarget, active: Boolean): DomainResult<SocialState> {
            write = target to active
            return result.await()
        }

        override suspend fun favorites(page: PageRequest) = error("Unexpected favorites list")
        override suspend fun savedPlaylists(page: PageRequest) = error("Unexpected saved playlists")
        override suspend fun copyPlaylist(sourceId: UUID, copyId: UUID, idempotencyKey: UUID) =
            error("Unexpected copy")

        override suspend fun publicCollection(profileId: UUID, kind: ShareKind, page: PageRequest) =
            error("Unexpected public collection")
    }
}
