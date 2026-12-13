package com.soundscape.app.presentation.profile

import com.soundscape.app.core.domain.model.AccountSession
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.EmailVerificationProof
import com.soundscape.app.core.domain.model.EmailVerificationPurpose
import com.soundscape.app.core.domain.model.RegistrationStatus
import com.soundscape.app.core.domain.repository.AccountRepository
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RegistrationViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val account = SignupAccount()
    private lateinit var model: RegistrationViewModel
    private val state get() = model.state.value

    @Before fun setup() {
        Dispatchers.setMain(dispatcher)
        model = RegistrationViewModel(account)
    }

    @After fun close() { Dispatchers.resetMain() }

    private fun fill() {
        model.edit(RegistrationField.Email, " a@example.test ")
        model.edit(RegistrationField.Password, " abcdef ")
        model.edit(RegistrationField.Repeat, " abcdef ")
    }

    @Test fun invalidAndPreviewNeverSend() = runTest {
        model.submit(true)
        assertEquals(RegistrationField.entries.toSet(), state.errors)
        fill()
        model.edit(RegistrationField.Repeat, "abcdef")
        model.submit(true)
        assertEquals(setOf(RegistrationField.Repeat), state.errors)
        fill()
        model.submit(false)
        runCurrent()
        assertEquals(0, account.calls)
    }

    @Test fun doubleSubmitAndSingleConsumption() = runTest {
        fill()
        model.toggleVisibility()
        assertTrue(state.visible)
        model.submit(true)
        model.submit(true)
        assertFalse(state.visible)
        assertFalse(state.toString().contains("abcdef"))
        advanceTimeBy(110)
        assertEquals(1, account.calls)
        assertEquals(RegistrationPhase.ConfirmationRequired, state.phase)
        assertTrue(state.password.isEmpty() && state.repeat.isEmpty())
        val pending = checkNotNull(model.takeConfirmation())
        assertEquals("profile/confirm-email", pending.route)
        assertEquals("a@example.test", pending.email)
        assertNull(model.takeConfirmation())
    }

    @Test fun leavingOrChangingAccountCancelsPendingResult() = runTest {
        fill()
        model.submit(true)
        runCurrent()
        model.clearForm()
        advanceTimeBy(110)
        assertEquals(RegistrationState(), state)
        fill()
        model.submit(true)
        runCurrent()
        account.session.value = AccountSession.Active(UUID.randomUUID())
        advanceTimeBy(110)
        assertEquals(RegistrationState(), state)
        assertNull(model.takeConfirmation())
    }

    @Test fun retryAfterLocksWithoutAutomaticResubmission() = runTest {
        fill()
        account.failure = DomainError.RateLimited(2.seconds)
        model.submit(true)
        advanceTimeBy(120)
        assertEquals(RegistrationPhase.RateLimited, state.phase)
        model.submit(true)
        advanceTimeBy(2000)
        assertFalse(state.locked)
        assertEquals(1, account.calls)
        account.failure = null
        model.submit(true)
        advanceTimeBy(120)
        assertEquals(RegistrationPhase.ConfirmationRequired, state.phase)
    }

    @Test fun rejectedSignupDoesNotExposeIdentityOrConfirm() = runTest {
        fill()
        listOf(DomainError.Timeout, DomainError.Network, DomainError.AlreadyExists,
            DomainError.Server, DomainError.Unexpected).forEach {
            account.failure = it
            model.submit(true)
            advanceTimeBy(110)
            val network = it == DomainError.Network || it == DomainError.Timeout
            assertEquals(if (network) RegistrationPhase.NetworkError else RegistrationPhase.Failed, state.phase)
            assertNull(model.takeConfirmation())
        }
        account.failure = DomainError.Validation("password", "weak_password")
        model.submit(true)
        advanceTimeBy(110)
        assertEquals(setOf(RegistrationField.Password), state.errors)
    }

    private class SignupAccount : AccountRepository {
        override val session = MutableStateFlow<AccountSession>(AccountSession.Guest)
        var calls = 0
        var failure: DomainError? = null

        override suspend fun register(email: String, password: String): DomainResult<RegistrationStatus> {
            calls++
            check(email == "a@example.test" && password == " abcdef ")
            delay(100)
            return failure?.let { DomainResult.Failure(it) }
                ?: DomainResult.Success(RegistrationStatus.CONFIRMATION_REQUIRED)
        }

        override suspend fun signIn(email: String, password: String) = error("Unexpected sign-in")
        override suspend fun currentUser() = error("Unexpected profile")
        override suspend fun verifyEmail(purpose: EmailVerificationPurpose, proof: EmailVerificationProof) =
            error("Unexpected verification")
        override suspend fun changePassword(password: String) = error("Unexpected change")
        override suspend fun recover(email: String) = error("Unexpected recovery")
        override suspend fun refresh() = error("Unexpected refresh")
        override suspend fun logout() = error("Unexpected logout")
        override suspend fun deleteAccount() = error("Unexpected deletion")
    }
}
