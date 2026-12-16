package com.soundscape.app.core.data

import com.soundscape.app.core.domain.model.AvatarChange
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.domain.model.ProfileEdit
import com.soundscape.app.core.domain.model.UserProfile
import com.soundscape.app.core.domain.model.profileNameError
import com.soundscape.app.core.domain.repository.ProfileEditor
import com.soundscape.app.core.network.ProfileApi
import dagger.Lazy
import java.util.UUID
import javax.inject.Inject
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class RemoteProfileEditor @Inject constructor(
    private val api: Lazy<ProfileApi>,
    private val remote: RemoteCall,
    private val state: SessionState,
    private val authorization: SessionAuthorization,
    private val media: RemoteMediaWriter,
) : ProfileEditor {
    override suspend fun update(edit: ProfileEdit) = updateFor(null, edit)

    internal suspend fun save(id: UUID, edit: ProfileEdit, image: MediaReference?): DomainResult<UserProfile> {
        if (image == null) return updateFor(id, edit)
        return media.upload(image, id).flatMap { path ->
            val result = updateFor(id, edit.copy(avatar = AvatarChange.Replace(path)))
            if (result is DomainResult.Failure) media.deleteUnattached(path)
            result
        }
    }

    private suspend fun updateFor(id: UUID?, edit: ProfileEdit): DomainResult<UserProfile> {
        profileNameError(edit.displayName)?.let { return DomainResult.Failure(it) }
        val dto = edit.toProfileDto()
        return state.withSession(id) { session ->
            authorization.request(session, retryAuth = true) { credential ->
                remote.execute({ api.get().update(dto, credential) }) { it.toProfile(session.tokens.id) }
            }
        }
    }

    override suspend fun uploadAvatar(image: MediaReference) = media.upload(image)
}

internal fun ProfileEdit.toProfileDto() = buildJsonObject {
    put("username", displayName.trim())
    bio?.trim()?.let { if (it.isEmpty()) put("bio", JsonNull) else put("bio", it) }
    when (val change = avatar) {
        AvatarChange.Keep -> Unit
        AvatarChange.Remove -> put("avatarPath", JsonNull)
        is AvatarChange.Replace -> put("avatarPath", change.path)
    }
}
