package com.soundscape.app.presentation.profile

import com.soundscape.app.core.domain.model.AvatarChange
import androidx.lifecycle.SavedStateHandle
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.domain.model.ProfileEdit
import com.soundscape.app.core.domain.model.ProfileMaterial
import com.soundscape.app.core.domain.model.PublicProfile
import com.soundscape.app.core.domain.model.UserProfile
import com.soundscape.app.core.domain.model.profileNameError
import com.soundscape.app.core.domain.repository.ProfileRepository
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.usecase.ProfileUseCases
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val alice = UserProfile(UUID.randomUUID(), "Алиса")
    private val maria = UserProfile(UUID.randomUUID(), "Мария")
    private val session = Session(alice)
    private val repository = Repository(alice, maria)

    @Before fun setup() { Dispatchers.setMain(dispatcher) }
    @After fun close() { Dispatchers.resetMain() }

    @Test fun validatesBlankAndUnicodeNameLength() {
        assertEquals("required", profileNameError("  \n")?.reason)
        assertEquals("max_40", profileNameError("a".repeat(41))?.reason)
        assertNull(profileNameError(" 🎵" + "а".repeat(39) + " "))
    }

    @Test fun savePreventsDuplicateRequestsThenKeepsDraftOnFailure() = runTest(dispatcher) {
        val model = ProfileViewModel(SavedStateHandle(), ProfileUseCases(session, repository))
        runCurrent()
        model.editName("  Новое имя ")
        val pending = CompletableDeferred<DomainResult<UserProfile>>()
        repository.pending = pending
        model.save()
        model.save()
        runCurrent()
        assertEquals(listOf("Новое имя"), repository.writes)
        assertTrue(model.editor.value!!.saving)
        pending.complete(DomainResult.Failure(DomainError.Server))
        runCurrent()
        assertEquals("  Новое имя ", model.editor.value!!.draft.name)
        assertEquals(DomainError.Server, model.editor.value!!.error)
        repository.pending = null
        model.save()
        runCurrent()
        assertTrue(model.editor.value!!.saved)
        assertEquals("Новое имя", model.editor.value!!.profile.displayName)
    }

    @Test fun longDescriptionAndOfflineDoNotWriteAnything() = runTest(dispatcher) {
        val model = ProfileViewModel(SavedStateHandle(), ProfileUseCases(session, repository))
        runCurrent()
        model.editBio("я".repeat(301))
        model.save()
        runCurrent()
        assertEquals(DomainError.Validation("bio", "too_long"), model.editor.value!!.error)
        assertEquals(301, model.editor.value!!.draft.bio.length)
        repository.offline.value = true
        runCurrent()
        model.save()
        assertTrue(model.editor.value!!.offline)
        assertTrue(repository.writes.isEmpty())
    }

    @Test fun savesPreviewAndTrimmedDescription() = runTest(dispatcher) {
        val model = ProfileViewModel(SavedStateHandle(), ProfileUseCases(session, repository))
        runCurrent()
        model.editBio(" Музыка ")
        model.editAvatar("content://gallery/1")
        model.save()
        runCurrent()
        assertTrue(model.editor.value!!.profile.hasAvatar)
        assertEquals("Музыка", model.editor.value!!.profile.bio)
        assertNull(model.editor.value!!.draft.avatar)
    }

    @Test fun failedReplacementKeepsCurrentAvatarAndDraftForRetry() = runTest(dispatcher) {
        val existing = alice.copy(hasAvatar = true, bio = "Old")
        val store = Repository(existing, maria)
        val model = ProfileViewModel(SavedStateHandle(), ProfileUseCases(session, store))
        runCurrent()
        model.editAvatar("content://gallery/2")
        model.editBio("")
        store.pending = CompletableDeferred(DomainResult.Failure(DomainError.Server))
        model.save()
        runCurrent()
        assertEquals(existing, model.editor.value!!.profile)
        assertEquals("content://gallery/2", model.editor.value!!.draft.avatar)
        assertTrue(!model.editor.value!!.saving)
        model.editAvatar(null)
        store.pending = null
        model.save()
        runCurrent()
        assertEquals(AvatarChange.Remove, store.lastEdit?.avatar)
        assertNull(model.editor.value!!.profile.bio)
        assertTrue(!model.editor.value!!.profile.hasAvatar)
    }

    @Test fun stalePickerCannotAttachImageToAnotherAccount() = runTest(dispatcher) {
        val model = ProfileViewModel(SavedStateHandle(), ProfileUseCases(session, repository))
        runCurrent()
        model.beginAvatarSelection()
        session.accountId.value = maria.id
        runCurrent()
        model.finishAvatarSelection("content://alice/private")
        assertNull(model.editor.value?.draft?.avatar)
    }

    @Test fun restoredDraftAndOfflineCacheAreScopedToTheirAccount() = runTest(dispatcher) {
        val handle = SavedStateHandle(mapOf("draftAccount" to alice.id.toString(), "draftName" to "Черновик Алисы"))
        repository.offline.value = true
        val model = ProfileViewModel(handle, ProfileUseCases(session, repository))
        runCurrent()
        assertEquals("Черновик Алисы", model.editor.value!!.draft.name)
        session.accountId.value = maria.id
        runCurrent()
        assertEquals(ProfileLoad.OfflineEmpty, model.own.value)
        assertNull(model.editor.value)
        assertNull(handle.get<String>("draftName"))
        session.accountId.value = null
        runCurrent()
        assertEquals(ProfileLoad.SignIn, model.own.value)
    }

    @Test fun guestUsesPublicProfileAndHandlesUnavailableResponse() = runTest(dispatcher) {
        session.accountId.value = null
        val model = ProfileViewModel(
            SavedStateHandle(mapOf("profileId" to maria.id.toString())), ProfileUseCases(session, repository),
        )
        runCurrent()
        assertEquals(ProfileLoad.Content(PublicProfile(maria, emptyList(), emptyList())), model.public.value)
        repository.publicError = DomainError.Forbidden
        model.reload()
        runCurrent()
        assertEquals(ProfileLoad.Unavailable, model.public.value)
    }

    @Test fun invalidPublicRouteDoesNotLoadPersonalProfile() = runTest(dispatcher) {
        val model = ProfileViewModel(
            SavedStateHandle(mapOf("profileId" to "invalid")), ProfileUseCases(session, repository),
        )
        runCurrent()
        assertEquals(ProfileLoad.Unavailable, model.public.value)
        assertEquals(ProfileLoad.Loading, model.own.value)
    }

    private class Session(user: UserProfile) : ProfileSession {
        override val accountId = MutableStateFlow<UUID?>(user.id)
        override suspend fun restore() = Unit
        override suspend fun signOut() { accountId.value = null }
        override suspend fun currentUser() = DomainResult.Success(null)
        override suspend fun signIn(email: String, password: String) =
            DomainResult.Failure(DomainError.InvalidCredentials)
    }

    private class Repository(private val own: UserProfile, private val public: UserProfile) : ProfileRepository {
        override val offline = MutableStateFlow(false)
        val writes = mutableListOf<String>()
        var lastEdit: ProfileEdit? = null
        var pending: CompletableDeferred<DomainResult<UserProfile>>? = null
        var publicError: DomainError? = null
        override fun isOffline() = offline.value
        override suspend fun own(id: UUID) = DomainResult.Success(if (id == own.id) own else public)
        override suspend fun public(id: UUID): DomainResult<PublicProfile> =
            publicError?.let { DomainResult.Failure(it) }
                ?: DomainResult.Success(PublicProfile(public, emptyList(), emptyList()))
        override suspend fun cachedOwn(id: UUID) = own.takeIf { it.id == id }
        override suspend fun cachedPublic(id: UUID) = null
        override suspend fun publicMaterial(owner: UUID, id: UUID, playlist: Boolean): DomainResult<ProfileMaterial> =
            DomainResult.Failure(DomainError.NotFound)
        override suspend fun save(id: UUID, edit: ProfileEdit, image: MediaReference?): DomainResult<UserProfile> {
            lastEdit = edit
            val name = edit.displayName
            writes += name
            val updated = own.copy(
                displayName = name,
                bio = (edit.bio ?: own.bio)?.ifBlank { null },
                hasAvatar = image != null || (own.hasAvatar && edit.avatar != AvatarChange.Remove),
            )
            return pending?.await() ?: DomainResult.Success(updated)
        }
    }
}
