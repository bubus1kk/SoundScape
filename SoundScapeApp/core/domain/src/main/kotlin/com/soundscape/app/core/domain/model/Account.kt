package com.soundscape.app.core.domain.model

import java.util.UUID

sealed interface AccountSession {
    data object Guest : AccountSession
    data object Expired : AccountSession
    data object Revoked : AccountSession
    data class Active(val userId: UUID, val role: AccountRole = AccountRole.USER) : AccountSession
}

enum class AccountRole { USER, EDITOR, ADMIN }

enum class SessionFailure { MISSING, EXPIRED, REVOKED }

enum class EmailVerificationPurpose { SIGN_UP, RECOVERY }

sealed interface EmailVerificationProof {
    class LinkHash(val tokenHash: String) : EmailVerificationProof
    class Code(val email: String, val code: String) : EmailVerificationProof
}

enum class RegistrationStatus { CONFIRMATION_REQUIRED, SIGNED_IN }

enum class AccountDeletionStatus { PENDING, DELETED }

sealed interface AvatarChange {
    data object Keep : AvatarChange
    data object Remove : AvatarChange
    data class Replace(val path: String) : AvatarChange
}

data class ProfileEdit(
    val displayName: String,
    val avatar: AvatarChange = AvatarChange.Keep,
    val bio: String? = null,
)
