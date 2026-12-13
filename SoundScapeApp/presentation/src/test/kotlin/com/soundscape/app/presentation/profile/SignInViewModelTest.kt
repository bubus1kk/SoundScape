package com.soundscape.app.presentation.profile

import com.soundscape.app.core.domain.model.AccountSession
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.EmailVerificationProof
import com.soundscape.app.core.domain.model.EmailVerificationPurpose
import com.soundscape.app.core.domain.model.UserProfile
import com.soundscape.app.core.domain.repository.AccountRepository
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SignInViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val account = SignInAccount()
    private lateinit var model: SignInViewModel
    private val state get() = model.state.value

    @Before fun setup() {
        Dispatchers.setMain(dispatcher)
        model = SignInViewModel(account) { dispatcher.scheduler.currentTime }
    }

    @After fun close() {
        model.clear()
        model.confirmation.clear()
        Dispatchers.resetMain()
    }

    @Test fun invalidFieldsAndSuccessfulSingleSubmit() = runTest {
        model.submit()
        assertEquals("required", state.emailError)
        assertTrue(state.passwordError)
        assertEquals(0, account.attempts)
        fill()
        model.togglePassword()
        assertTrue(state.passwordVisible)
        assertFalse(state.toString().contains(state.password))
        model.submit()
        model.submit()
        assertEquals(SignInPhase.SigningIn, state.phase)
        runCurrent()
        assertEquals(1, account.attempts)
        assertEquals("a@example.test" to " x ", account.input)
        account.result.complete(DomainResult.Success(account.profile))
        runCurrent()
        assertEquals(SignInPhase.SignedIn, state.phase)
        assertEquals("", state.password)
        assertFalse(state.passwordVisible)
    }

    @Test fun unconfirmedSignInWaitsForExplicitResend() = runTest {
        fill()
        model.submit()
        account.result.complete(DomainResult.Failure(DomainError.EmailNotConfirmed))
        runCurrent()
        assertEquals(SignInPhase.EmailNotConfirmed, state.phase)
        assertEquals("", state.password)
        assertEquals(0, account.resends)
        assertTrue(model.prepareConfirmation())
        assertFalse(model.prepareConfirmation())
        assertEquals("a@example.test", model.confirmation.state.value.email)
        assertEquals(0L, model.confirmation.state.value.seconds)
        model.confirmation.resend()
        runCurrent()
        assertEquals(1, account.resends)
        assertEquals(60L, model.confirmation.state.value.seconds)
        model.confirmation.edit("012345")
        model.confirmation.verify()
        runCurrent()
        assertEquals(ConfirmationPhase.Done, model.confirmation.state.value.phase)
    }

    @Test fun retryAfterBlocksSubmitAndBackCancelsAnyLateResult() = runTest {
        fill()
        model.submit()
        account.result.complete(DomainResult.Failure(DomainError.RateLimited(3.seconds)))
        runCurrent()
        assertEquals(3L, state.retrySeconds)
        model.submit()
        assertEquals(1, account.attempts)
        advanceTimeBy(3001)
        assertEquals(0L, state.retrySeconds)
        account.result = CompletableDeferred()
        model.submit()
        runCurrent()
        assertEquals(2, account.attempts)
        model.clear()
        account.result.complete(DomainResult.Success(account.profile))
        runCurrent()
        assertEquals(SignInPhase.Editing, state.phase)
        assertEquals("", state.password)
    }

    @Test fun expiredAndRevokedSessionAndRecoveryPrefill() = runTest {
        account.session.value = AccountSession.Expired
        runCurrent()
        assertEquals(SignInPhase.Expired, state.phase)
        fill()
        val email = state.email
        assertTrue(model.prepareRecovery())
        assertEquals(email, state.email)
        assertEquals("", state.password)
        account.session.value = AccountSession.Revoked
        model.clear()
        assertEquals(SignInPhase.Revoked, state.phase)
    }

    @Test fun typedErrorsHaveDistinctPresentationStates() = runTest {
        val failures = mapOf(
            DomainError.InvalidCredentials to SignInPhase.InvalidCredentials,
            DomainError.Network to SignInPhase.Offline,
            DomainError.Timeout to SignInPhase.TimedOut,
            DomainError.SignInProfileUnavailable to SignInPhase.ProfileUnavailable,
            DomainError.Server to SignInPhase.Failed,
        )
        for ((error, phase) in failures) {
            fill()
            account.result = CompletableDeferred(DomainResult.Failure(error))
            model.submit()
            runCurrent()
            assertEquals(phase, state.phase)
        }
    }

    private fun fill() {
        model.editEmail(" a@example.test ")
        model.editPassword(" x ")
    }

    private class SignInAccount : AccountRepository {
        override val session = MutableStateFlow<AccountSession>(AccountSession.Guest)
        val profile = UserProfile(UUID.randomUUID(), "Synthetic")
        var result = CompletableDeferred<DomainResult<UserProfile>>()
        var attempts = 0
        var resends = 0
        var input: Pair<String, String>? = null

        override suspend fun signIn(email: String, password: String): DomainResult<UserProfile> {
            attempts++
            input = email to password
            return result.await()
        }

        override suspend fun currentUser() = DomainResult.Success(profile)
        override suspend fun resendSignup(email: String): DomainResult<Unit> {
            resends++
            return DomainResult.Success(Unit)
        }
        override suspend fun verifyEmail(purpose: EmailVerificationPurpose, proof: EmailVerificationProof):
            DomainResult<AccountSession> {
            check(purpose == EmailVerificationPurpose.SIGN_UP)
            check(proof is EmailVerificationProof.Code && proof.code == "012345")
            session.value = AccountSession.Active(profile.id)
            return DomainResult.Success(session.value)
        }
        override suspend fun register(email: String, password: String) = error("Unexpected signup")
        override suspend fun recover(email: String) = error("Unexpected recovery")
        override suspend fun changePassword(password: String) = error("Unexpected change")
        override suspend fun refresh() = error("Unexpected refresh")
        override suspend fun logout() = error("Unexpected logout")
        override suspend fun deleteAccount() = error("Unexpected deletion")
    }
}
