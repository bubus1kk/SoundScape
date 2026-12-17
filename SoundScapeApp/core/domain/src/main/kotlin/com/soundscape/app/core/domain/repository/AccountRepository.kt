package com.soundscape.app.core.domain.repository

import com.soundscape.app.core.domain.model.AccountDeletionStatus
import com.soundscape.app.core.domain.model.AccountSession
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.EmailVerificationProof
import com.soundscape.app.core.domain.model.EmailVerificationPurpose
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.domain.model.ProfileEdit
import com.soundscape.app.core.domain.model.RegistrationStatus
import com.soundscape.app.core.domain.model.UserProfile
import kotlinx.coroutines.flow.StateFlow

interface AccountRepository : AuthRepository {
    val session: StateFlow<AccountSession>

    suspend fun register(email: String, password: String): DomainResult<RegistrationStatus>

    suspend fun verifyEmail(
        purpose: EmailVerificationPurpose,
        proof: EmailVerificationProof,
    ): DomainResult<AccountSession>

    suspend fun resendSignup(email: String): DomainResult<Unit>

    suspend fun recover(email: String): DomainResult<Unit>

    suspend fun changePassword(password: String): DomainResult<Unit>

    suspend fun refresh(): DomainResult<AccountSession>

    suspend fun logout(): DomainResult<Unit>

    suspend fun deleteAccount(): DomainResult<AccountDeletionStatus>
}

interface ProfileEditor {
    suspend fun update(edit: ProfileEdit): DomainResult<UserProfile>

    suspend fun uploadAvatar(image: MediaReference): DomainResult<String>
}
