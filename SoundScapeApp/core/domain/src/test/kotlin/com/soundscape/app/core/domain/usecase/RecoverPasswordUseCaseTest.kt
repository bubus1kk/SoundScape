package com.soundscape.app.core.domain.usecase

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.SessionFailure
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoverPasswordUseCaseTest {
    private val attempt = RecordedAttempt()
    private val opened = mutableListOf<String>()
    private val useCase = RecoverPasswordUseCase { email -> opened += email; attempt }

    @Test fun onlyValidNormalizedEmailCreatesAnAttempt() {
        assertTrue(useCase.open("no-at.test") is DomainResult.Failure)
        assertTrue(useCase.open("  ") is DomainResult.Failure)
        assertTrue(opened.isEmpty())
        assertEquals(DomainResult.Success(attempt), useCase.open(" user@example.test "))
        assertEquals(listOf("user@example.test"), opened)
    }

    @Test fun onlySixAsciiDigitsReachRecoveryAndContextErrorsPropagate() = runTest {
        for (code in listOf("", "12345", "1234567", "١23456")) {
            assertEquals(failure("proof", "invalid_code"), useCase.verify(attempt, code))
        }
        assertTrue(attempt.codes.isEmpty())
        assertEquals(DomainResult.Success(Unit), useCase.verify(attempt, "012345"))
        assertEquals(listOf("012345"), attempt.codes)
        attempt.close()
        val expired = DomainResult.Failure(DomainError.SessionUnavailable(SessionFailure.EXPIRED))
        assertEquals(expired, useCase.verify(attempt, "012345"))
        assertEquals(expired, useCase.changePassword(attempt, "password", "password"))
    }

    @Test fun passwordUsesSignupLengthAndExactConfirmationWithoutNormalization() = runTest {
        assertEquals(failure("password", "required"), useCase.changePassword(attempt, "", ""))
        assertEquals(failure("password", "too_short"), useCase.changePassword(attempt, "1234567", "1234567"))
        assertEquals(failure("repeat_password", "required"), useCase.changePassword(attempt, " 1234567", ""))
        assertEquals(failure("repeat_password", "mismatch"), useCase.changePassword(attempt, " 1234567", "1234567 "))
        assertTrue(attempt.passwords.isEmpty())
        assertEquals(DomainResult.Success(Unit), useCase.changePassword(attempt, " 1234567", " 1234567"))
        assertEquals(listOf(" 1234567"), attempt.passwords)
    }

    private fun failure(field: String, reason: String) = DomainResult.Failure(DomainError.Validation(field, reason))

    private class RecordedAttempt : RecoveryAttempt {
        override val invalidated = MutableStateFlow(false)
        val codes = mutableListOf<String>()
        val passwords = mutableListOf<String>()

        override suspend fun sendCode() = DomainResult.Success(Unit)
        override suspend fun verify(code: String): DomainResult<Unit> = record(codes, code)
        override suspend fun changePassword(password: String): DomainResult<Unit> = record(passwords, password)

        private fun record(values: MutableList<String>, value: String): DomainResult<Unit> =
            if (invalidated.value) DomainResult.Failure(DomainError.SessionUnavailable(SessionFailure.EXPIRED))
            else DomainResult.Success(Unit).also { values += value }

        override fun close() { invalidated.value = true }
    }
}
