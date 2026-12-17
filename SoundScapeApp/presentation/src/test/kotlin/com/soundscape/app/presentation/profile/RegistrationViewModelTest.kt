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
        model = RegistrationViewModel(account) { dispatcher.scheduler.currentTime }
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

    @Test fun confirmationUsesDeadlineAndSerializesActions() = runTest(dispatcher) {
        val flow = model.confirmation
        val email = "a@example.test"
        val state = flow.state
        advanceTimeBy(1234)
        flow.begin(PendingConfirmation(email, 0))
        runCurrent()
        assertEquals(59L, state.value.seconds)
        flow.resend()
        flow.edit("0x1٢234567")
        assertEquals("012345", state.value.code)
        assertTrue(state.value.ready)
        assertFalse(state.value.toString().contains(email))
        advanceTimeBy(58766)
        runCurrent()
        assertEquals(0, account.calls)
        assertEquals(0L, state.value.seconds)
        flow.resend()
        flow.verify()
        flow.resend()
        advanceTimeBy(101)
        assertEquals(1, account.calls)
        assertEquals(60L, state.value.seconds)
        assertEquals("", state.value.code)
        flow.edit("012345")
        account.failure = DomainError.Validation("proof", "invalid_code")
        flow.verify()
        flow.verify()
        advanceTimeBy(101)
        assertEquals(ConfirmationPhase.Invalid, state.value.phase)
        account.failure = DomainError.Network
        flow.verify()
        advanceTimeBy(101)
        assertEquals(ConfirmationPhase.Offline, state.value.phase)
        account.failure = null
        flow.verify()
        advanceTimeBy(101)
        assertEquals(ConfirmationState(phase = ConfirmationPhase.Done), state.value)
        assertEquals(4, account.calls)
    }

    @Test fun clearCancelsPendingVerificationAndRateLimitExtendsCooldown() = runTest(dispatcher) {
        val flow = model.confirmation
        flow.begin(PendingConfirmation("a@example.test", 0))
        advanceTimeBy(60001)
        account.failure = DomainError.RateLimited(90.seconds)
        flow.resend()
        advanceTimeBy(101)
        assertEquals(90L, flow.state.value.seconds)
        flow.edit("012345")
        flow.verify()
        runCurrent()
        flow.clear()
        advanceTimeBy(500)
        assertEquals(ConfirmationState(), flow.state.value)
        assertEquals(AccountSession.Guest, account.session.value)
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
        private val id = UUID.randomUUID()
        override suspend fun currentUser() =
            DomainResult.Success(com.soundscape.app.core.domain.model.UserProfile(id, "demo"))
        override suspend fun verifyEmail(
            purpose: EmailVerificationPurpose, proof: EmailVerificationProof,
        ): DomainResult<AccountSession> {
            check(purpose == EmailVerificationPurpose.SIGN_UP)
            check(proof is EmailVerificationProof.Code && proof.code == "012345")
            calls++
            delay(100)
            failure?.let { return DomainResult.Failure(it) }
            session.value = AccountSession.Active(id)
            return DomainResult.Success(session.value)
        }
        override suspend fun changePassword(password: String) = error("Unexpected change")
        override suspend fun resendSignup(email: String): DomainResult<Unit> {
            calls++
            delay(100)
            return failure?.let { DomainResult.Failure(it) } ?: DomainResult.Success(Unit)
        }
        override suspend fun recover(email: String) = error("Unexpected recovery")
        override suspend fun refresh() = error("Unexpected refresh")
        override suspend fun logout() = error("Unexpected logout")
        override suspend fun deleteAccount() = error("Unexpected deletion")
    }
}
