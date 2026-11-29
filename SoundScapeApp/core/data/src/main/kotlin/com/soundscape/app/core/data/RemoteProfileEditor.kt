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
import javax.inject.Inject
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Profile changes and avatar staging using the same encrypted account session. */
class RemoteProfileEditor @Inject constructor(
    private val api: Lazy<ProfileApi>,
    private val remote: RemoteCall,
    private val state: SessionState,
    private val authorization: SessionAuthorization,
    private val media: RemoteMediaWriter,
) : ProfileEditor {
    override suspend fun update(edit: ProfileEdit): DomainResult<UserProfile> {
        profileNameError(edit.displayName)?.let { return DomainResult.Failure(it) }
        val dto = edit.toProfileDto()
        return state.withSession { session ->
            authorization.request(session, retryAuth = true) { credential ->
                remote.execute({ api.get().update(dto, credential) }) { it.toProfile(session.tokens.id) }
            }
        }
    }

    override suspend fun uploadAvatar(image: MediaReference) = media.upload(image)
}

internal fun ProfileEdit.toProfileDto() = buildJsonObject {
    put("username", displayName.trim())
    when (val change = avatar) {
        AvatarChange.Keep -> Unit
        AvatarChange.Remove -> put("avatarPath", JsonNull)
        is AvatarChange.Replace -> put("avatarPath", change.path)
    }
}
