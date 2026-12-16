package com.soundscape.app.presentation.profile

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.soundscape.app.core.domain.model.AvatarChange
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.domain.model.ProfileEdit
import com.soundscape.app.core.domain.model.ProfileMaterial
import com.soundscape.app.core.domain.model.PublicProfile
import com.soundscape.app.core.domain.model.UserProfile
import com.soundscape.app.core.domain.model.hasGeneratedName
import com.soundscape.app.core.domain.usecase.ProfileUseCases
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val SAVE_TIMEOUT_MS = 60_000L

sealed interface ProfileLoad<out T> {
    data object Loading : ProfileLoad<Nothing>
    data object SignIn : ProfileLoad<Nothing>
    data object OfflineEmpty : ProfileLoad<Nothing>
    data object Unavailable : ProfileLoad<Nothing>
    data object Error : ProfileLoad<Nothing>
    data class Content<T>(val data: T, val offline: Boolean = false) : ProfileLoad<T>
}

data class ProfileDraft(
    val name: String,
    val bio: String,
    val avatar: String? = null,
    val remove: Boolean = false,
)

data class ProfileEditorState(
    val profile: UserProfile,
    val draft: ProfileDraft,
    val offline: Boolean,
    val saving: Boolean = false,
    val error: DomainError? = null,
    val saved: Boolean = false,
) {
    val hasPhoto get() = draft.avatar != null || (profile.hasAvatar && !draft.remove)
    val dirty get() = draft.bio != profile.bio.orEmpty() || draft.avatar != null ||
        draft.remove || draft.name != profile.displayName
}

@HiltViewModel
@Suppress("TooManyFunctions")
class ProfileViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val actions: ProfileUseCases,
) : ViewModel() {
    private val publicArgument = savedState.get<String>("profileId")
    private val materialArgument = savedState.get<String>("materialId")
    private val publicId = uuid(publicArgument)
    private val materialId = uuid(materialArgument)
    private val playlist = savedState.get<String>("kind") == "playlist"
    private val revision = MutableStateFlow(0)
    private val mutableOwn = MutableStateFlow<ProfileLoad<UserProfile>>(ProfileLoad.Loading)
    private val mutablePublic = MutableStateFlow<ProfileLoad<PublicProfile>>(ProfileLoad.Loading)
    private val mutableMaterial = MutableStateFlow<ProfileLoad<ProfileMaterial>>(ProfileLoad.Loading)
    private val mutableEditor = MutableStateFlow<ProfileEditorState?>(null)
    private var saveJob: Job? = null

    val own = mutableOwn.asStateFlow()
    val public = mutablePublic.asStateFlow()
    val material = mutableMaterial.asStateFlow()
    val editor = mutableEditor.asStateFlow()

    init {
        viewModelScope.launch {
            actions.restore()
            combine(actions.accountId, actions.offline, revision) { id, offline, _ -> id to offline }
                .collectLatest { (id, offline) ->
                    val target = publicId
                    when {
                        publicArgument == null -> loadOwn(id, offline)
                        target == null -> {
                            mutablePublic.value = ProfileLoad.Unavailable
                            mutableMaterial.value = ProfileLoad.Unavailable
                        }
                        materialArgument == null -> loadPublic(target, offline)
                        materialId != null -> loadMaterial(target, materialId)
                        else -> mutableMaterial.value = ProfileLoad.Unavailable
                    }
                }
        }
    }

    val accountId = actions.accountId
    val signInIdentity = actions.signInIdentity

    suspend fun loadPrivateEmail(profile: UserProfile, identity: UUID): String? {
        fun ownsProfile() = accountId.value == profile.id && signInIdentity.value == identity
        if (!profile.hasGeneratedName() || !ownsProfile()) return null
        val email = (actions.privateEmail(profile.id) as? DomainResult.Success)?.value
        return email?.takeIf { ownsProfile() }
    }

    fun reload() { revision.update { it + 1 } }

    fun showSavedProfile() {
        val owner = accountId.value ?: return
        viewModelScope.launch {
            val saved = actions.cachedOwn(owner)
            if (owner == accountId.value) {
                if (saved != null) mutableOwn.value = ProfileLoad.Content(saved, actions.isOffline())
                reload()
            }
        }
    }

    private suspend fun loadOwn(id: UUID?, offline: Boolean) {
        if (savedState.get<String>("draftAccount") != id?.toString()) clearDraft()
        if (id == null) {
            saveJob?.cancel()
            mutableEditor.value = null
            mutableOwn.value = ProfileLoad.SignIn
            return
        }
        if (mutableEditor.value?.profile?.id != id) {
            saveJob?.cancel()
            mutableEditor.value = null
            mutableOwn.value = ProfileLoad.Loading
        }
        val result = if (offline) offlineState(actions.cachedOwn(id))
        else state(actions.own(id), public = false) { actions.cachedOwn(id) }
        if (actions.accountId.value != id) return
        mutableOwn.value = result
        if (result is ProfileLoad.Content) {
            val profile = result.data
            val previous = mutableEditor.value
            val draft = previous?.draft?.takeIf { previous.dirty || previous.saving } ?: restoredDraft(profile)
            mutableEditor.value = ProfileEditorState(
                profile, draft, result.offline,
                saving = previous?.saving == true, error = previous?.error, saved = previous?.saved == true,
            )
        } else if (result is ProfileLoad.SignIn) {
            mutableEditor.value = null
        } else {
            mutableEditor.update { it?.copy(offline = offline) }
        }
    }

    private suspend fun loadPublic(id: UUID, offline: Boolean) {
        if (!offline && mutablePublic.value !is ProfileLoad.Content) mutablePublic.value = ProfileLoad.Loading
        mutablePublic.value = if (offline) offlineState(actions.cachedPublic(id))
        else state(actions.public(id), public = true) { actions.cachedPublic(id) }
    }

    private suspend fun loadMaterial(owner: UUID, id: UUID) {
        if (mutableMaterial.value !is ProfileLoad.Content) mutableMaterial.value = ProfileLoad.Loading
        mutableMaterial.value = state(actions.publicMaterial(owner, id, playlist), public = true) {
            val snapshot = actions.cachedPublic(owner)
            val list = if (playlist) snapshot?.playlists else snapshot?.pins
            list?.firstOrNull { it.id == id }
        }
    }

    private suspend fun <T> state(result: DomainResult<T>, public: Boolean, cache: suspend () -> T?): ProfileLoad<T> =
        when (result) {
            is DomainResult.Success -> ProfileLoad.Content(result.value)
            is DomainResult.Failure -> when (result.error) {
                DomainError.Network -> offlineState(cache())
                DomainError.Unauthenticated -> if (public) ProfileLoad.Unavailable else ProfileLoad.SignIn
                DomainError.Forbidden, DomainError.NotFound ->
                    if (public) ProfileLoad.Unavailable else ProfileLoad.Error
                else -> ProfileLoad.Error
            }
        }

    private fun <T> offlineState(cached: T?): ProfileLoad<T> =
        cached?.let { ProfileLoad.Content(it, offline = true) } ?: ProfileLoad.OfflineEmpty

    fun editName(value: String) = changeDraft { it.copy(name = value) }
    fun editBio(value: String) = changeDraft { it.copy(bio = value) }
    fun beginAvatarSelection() {
        savedState["pickerOwner"] = mutableEditor.value?.profile?.id?.toString()
    }

    fun finishAvatarSelection(uri: String?) {
        val owner = savedState.remove<String>("pickerOwner") ?: return
        if (uri != null && owner == actions.accountId.value?.toString()) editAvatar(uri)
    }

    fun editAvatar(value: String?) = changeDraft {
        it.copy(avatar = value, remove = value == null && mutableEditor.value?.profile?.hasAvatar == true)
    }

    private fun changeDraft(transform: (ProfileDraft) -> ProfileDraft) {
        val current = mutableEditor.value ?: return
        if (current.saving || actions.accountId.value != current.profile.id) return
        val draft = transform(current.draft)
        savedState["draftAccount"] = current.profile.id.toString()
        savedState["draftName"] = draft.name
        savedState["draftBio"] = draft.bio
        savedState["draftAvatar"] = draft.avatar
        savedState["draftRemove"] = draft.remove
        mutableEditor.value = current.copy(draft = draft, error = null)
    }

    @Suppress("ReturnCount")
    fun save() {
        val current = mutableEditor.value ?: return
        if (current.saving || current.offline || actions.isOffline()) return
        if (actions.accountId.value != current.profile.id) return
        if (!current.dirty) return
        mutableEditor.value = current.copy(saving = true, error = null)
        saveJob = viewModelScope.launch {
            val draft = current.draft
            val change = if (draft.remove) AvatarChange.Remove else AvatarChange.Keep
            val edit = ProfileEdit(draft.name, change, draft.bio.takeIf { it != current.profile.bio.orEmpty() })
            val result = withTimeoutOrNull(SAVE_TIMEOUT_MS) {
                actions.save(current.profile.id, edit, draft.avatar?.let(::MediaReference))
            } ?: DomainResult.Failure(DomainError.Timeout)
            if (actions.accountId.value != current.profile.id) return@launch
            mutableEditor.update { editor ->
                editor?.let {
                    when (result) {
                        is DomainResult.Success -> {
                            mutableOwn.value = ProfileLoad.Content(result.value)
                            clearDraft()
                            ProfileEditorState(result.value, restoredDraft(result.value), offline = false, saved = true)
                        }
                        is DomainResult.Failure -> it.copy(saving = false, error = result.error)
                    }
                }
            }
        }
    }

    private fun restoredDraft(profile: UserProfile) = ProfileDraft(
        savedState.get<String>("draftName") ?: profile.displayName,
        savedState.get<String>("draftBio") ?: profile.bio.orEmpty(),
        savedState.get<String>("draftAvatar"),
        savedState.get<Boolean>("draftRemove") == true,
    )

    private fun clearDraft() {
        savedState.remove<String>("pickerOwner")
        savedState.remove<String>("draftAccount")
        savedState.remove<String>("draftName")
        savedState.remove<String>("draftBio")
        savedState.remove<String>("draftAvatar")
        savedState.remove<Boolean>("draftRemove")
    }

    fun signOut(onComplete: () -> Unit) {
        mutableOwn.value = ProfileLoad.SignIn
        mutableEditor.value = null
        clearDraft()
        viewModelScope.launch {
            actions.signOut()
            onComplete()
        }
    }

    private fun uuid(value: String?): UUID? = value?.let { runCatching { UUID.fromString(it) }.getOrNull() }
}
