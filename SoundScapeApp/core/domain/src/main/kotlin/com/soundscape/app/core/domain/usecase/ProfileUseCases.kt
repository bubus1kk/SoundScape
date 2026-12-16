package com.soundscape.app.core.domain.usecase

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.domain.model.ProfileEdit
import com.soundscape.app.core.domain.model.UserProfile
import com.soundscape.app.core.domain.model.profileNameError
import com.soundscape.app.core.domain.repository.ProfileRepository
import com.soundscape.app.core.domain.repository.ProfileSession
import java.util.UUID

const val PROFILE_BIO_LIMIT = 300

class ProfileUseCases(private val session: ProfileSession, private val profiles: ProfileRepository) {
    val accountId get() = session.accountId
    val signInIdentity get() = session.signInIdentity
    val offline get() = profiles.offline
    fun isOffline() = profiles.isOffline()
    suspend fun restore() = session.restore()
    suspend fun privateEmail(id: UUID) = session.privateEmail(id)
    suspend fun signOut() = session.signOut()
    suspend fun own(id: UUID) = profiles.own(id)
    suspend fun cachedOwn(id: UUID) = profiles.cachedOwn(id)
    suspend fun public(id: UUID) = profiles.public(id)
    suspend fun cachedPublic(id: UUID) = profiles.cachedPublic(id)
    suspend fun publicMaterial(owner: UUID, id: UUID, playlist: Boolean) = profiles.publicMaterial(owner, id, playlist)

    suspend fun save(id: UUID, edit: ProfileEdit, image: MediaReference?): DomainResult<UserProfile> {
        val bio = edit.bio?.trim()
        val error = profileNameError(edit.displayName) ?: when {
            accountId.value != id -> DomainError.Forbidden
            bio != null && bio.codePointCount(0, bio.length) > PROFILE_BIO_LIMIT ->
                DomainError.Validation("bio", "too_long")
            else -> null
        }
        return if (error != null) DomainResult.Failure(error)
        else profiles.save(id, edit.copy(displayName = edit.displayName.trim(), bio = bio), image)
    }
}
