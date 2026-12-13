package com.soundscape.app.core.domain.usecase

import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.invalid
import kotlinx.coroutines.flow.StateFlow

/** Creates an in-memory recovery attempt bound to one email address. */
fun interface PasswordRecovery {
    fun open(email: String): RecoveryAttempt
}

/** This capability is independent of the application's signed-in account. */
interface RecoveryAttempt {
    val invalidated: StateFlow<Boolean>
    suspend fun sendCode(): DomainResult<Unit>
    suspend fun verify(code: String): DomainResult<Unit>
    suspend fun changePassword(password: String): DomainResult<Unit>
    fun close()
}

class RecoverPasswordUseCase(private val recovery: PasswordRecovery) {
    fun open(input: String): DomainResult<RecoveryAttempt> {
        val email = input.trim()
        if (email.isEmpty()) return invalid("email", "required")
        val error = registrationEmailError(email)
        return if (error == null) DomainResult.Success(recovery.open(email)) else DomainResult.Failure(error)
    }

    suspend fun verify(attempt: RecoveryAttempt, code: String): DomainResult<Unit> =
        if (otpPattern.matches(code)) attempt.verify(code) else invalid("proof", "invalid_code")

    suspend fun changePassword(attempt: RecoveryAttempt, password: String, repeated: String): DomainResult<Unit> =
        when {
            password.isEmpty() -> invalid("password", "required")
            !validRegistrationLength(password) -> invalid("password", "too_short")
            repeated.isEmpty() -> invalid("repeat_password", "required")
            repeated != password -> invalid("repeat_password", "mismatch")
            else -> attempt.changePassword(password)
        }

    private companion object {
        val otpPattern = Regex("[0-9]{6}")
    }
}
