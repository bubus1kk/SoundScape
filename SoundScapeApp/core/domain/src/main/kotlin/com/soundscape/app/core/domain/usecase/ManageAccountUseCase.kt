package com.soundscape.app.core.domain.usecase

import com.soundscape.app.core.domain.model.AccountDeletionStatus
import com.soundscape.app.core.domain.model.AccountSession
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.EmailVerificationProof
import com.soundscape.app.core.domain.model.EmailVerificationPurpose
import com.soundscape.app.core.domain.model.invalid
import com.soundscape.app.core.domain.model.ProfileEdit
import com.soundscape.app.core.domain.model.profileNameError
import com.soundscape.app.core.domain.model.RegistrationStatus
import com.soundscape.app.core.domain.model.UserProfile
import com.soundscape.app.core.domain.repository.AccountRepository
import com.soundscape.app.core.domain.repository.ProfileEditor

class ManageAccountUseCase(private val account: AccountRepository) {
    suspend fun register(email: String, password: String): DomainResult<RegistrationStatus> {
        val error = registrationEmailError(email)
        return when {
            error != null -> DomainResult.Failure(error)
            password.isEmpty() -> invalid("password", "required")
            !validRegistrationLength(password) -> invalid("password", "too_short")
            else -> account.register(email.trim(), password)
        }
    }

    suspend fun resendSignup(email: String): DomainResult<Unit> =
        registrationEmailError(email)?.let { DomainResult.Failure(it) } ?: account.resendSignup(email.trim())

    suspend fun recover(email: String): DomainResult<Unit> =
        emailError(email)?.let { DomainResult.Failure(it) } ?: account.recover(email)

    suspend fun verify(
        purpose: EmailVerificationPurpose,
        proof: EmailVerificationProof,
    ): DomainResult<AccountSession> {
        val validation = when (proof) {
            is EmailVerificationProof.LinkHash -> validateProof(proof.tokenHash)
            is EmailVerificationProof.Code -> emailError(proof.email)?.let { DomainResult.Failure(it) }
                ?: if (purpose == EmailVerificationPurpose.SIGN_UP && !Regex("[0-9]{6}").matches(proof.code)) {
                    invalid("proof", "invalid_code")
                } else validateProof(proof.code)
        }
        if (validation is DomainResult.Failure) return validation
        return account.verifyEmail(purpose, proof)
    }

    private fun validateProof(proof: String): DomainResult<Unit> =
        if (proof.isBlank()) invalid("proof", "required") else DomainResult.Success(Unit)

    suspend fun changePassword(password: String): DomainResult<Unit> =
        if (password.isEmpty()) invalid("password", "required") else account.changePassword(password)

    suspend fun delete(confirmed: Boolean): DomainResult<AccountDeletionStatus> =
        if (!confirmed) invalid("confirmation", "required") else account.deleteAccount()
}

class EditProfileUseCase(private val editor: ProfileEditor) {
    suspend operator fun invoke(edit: ProfileEdit): DomainResult<UserProfile> {
        val nameError = profileNameError(edit.displayName)
        if (nameError != null) return DomainResult.Failure(nameError)
        return editor.update(edit.copy(displayName = edit.displayName.trim()))
    }
}

private const val MIN_PASSWORD = 8

fun validRegistrationLength(password: String): Boolean =
    password.codePointCount(0, password.length) >= MIN_PASSWORD

fun registrationEmailError(input: String): DomainError.Validation? {
    val email = input.trim()
    val local = email.substringBefore('@')
    val malformed = local.startsWith('.') || local.endsWith('.') || ".." in email
    val invalid = malformed || local.any { it.isISOControl() || it in "(),:;<>[]\\\"" } ||
        email.substringAfter('@').split('.').any { label ->
            label.startsWith('-') || label.endsWith('-') || label.any { !it.isLetterOrDigit() && it != '-' }
        }
    return if (invalid) DomainError.Validation("email", "invalid_email") else emailError(email)
}

internal fun emailError(email: String): DomainError.Validation? {
    val parts = email.split('@')
    val valid = parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank() &&
        email.none { it.isWhitespace() } && '.' in parts[1] && !parts[1].startsWith('.') && !parts[1].endsWith('.')
    return if (valid) null else DomainError.Validation("email", "invalid_email")
}
