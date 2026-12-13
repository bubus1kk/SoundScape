package com.soundscape.app.presentation.profile

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.soundscape.app.core.domain.model.AccountSession
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.SessionFailure
import com.soundscape.app.core.domain.repository.AccountRepository
import com.soundscape.app.core.domain.usecase.SignInUseCase
import com.soundscape.app.core.domain.usecase.signInEmailError
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class SignInPhase {
    Editing, InvalidFields, SigningIn, InvalidCredentials, EmailNotConfirmed, Offline, TimedOut,
    RateLimited, Expired, Revoked, ProfileUnavailable, Failed, SignedIn,
}

data class SignInState(
    val email: String = "",
    val password: String = "",
    val passwordVisible: Boolean = false,
    val phase: SignInPhase = SignInPhase.Editing,
    val emailError: String? = null,
    val passwordError: Boolean = false,
    val retrySeconds: Long = 0,
    val recoveryNotice: Boolean = false,
) {
    val busy get() = phase == SignInPhase.SigningIn || phase == SignInPhase.SignedIn
    override fun toString() = "SignInState($phase)"
}

data class SignInActions(
    val back: () -> Unit,
    val editEmail: (String) -> Unit,
    val editPassword: (String) -> Unit,
    val togglePassword: () -> Unit,
    val submit: () -> Unit,
    val register: () -> Unit,
    val confirm: () -> Unit,
    val recover: () -> Unit,
    val dismissRecovery: () -> Unit,
)

@HiltViewModel
class SignInViewModel internal constructor(
    private val account: AccountRepository,
    private val now: () -> Long,
) : ViewModel() {
    @Inject constructor(account: AccountRepository) : this(account, SystemClock::elapsedRealtime)
    private val grant = SignInUseCase(account)
    private val mutable = MutableStateFlow(SignInState(phase = sessionPhase()))
    val state = mutable.asStateFlow()
    val confirmation = EmailConfirmation(account, viewModelScope, now)
    private var request: Job? = null
    private var timer: Job? = null

    init {
        viewModelScope.launch {
            account.session.collect {
                val form = mutable.value
                if (form.phase == SignInPhase.Editing) mutable.value = form.copy(phase = sessionPhase())
            }
        }
    }

    private fun sessionPhase() = when (account.session.value) {
        AccountSession.Expired -> SignInPhase.Expired
        AccountSession.Revoked -> SignInPhase.Revoked
        else -> SignInPhase.Editing
    }

    fun editEmail(email: String) = edit { copy(email = email, emailError = null) }

    fun editPassword(password: String) = edit { copy(password = password, passwordError = false) }

    private fun edit(change: SignInState.() -> SignInState) {
        val form = mutable.value
        if (!form.busy) {
            val phase = if (form.retrySeconds > 0) SignInPhase.RateLimited else sessionPhase()
            mutable.value = form.change().copy(phase = phase)
        }
    }

    fun togglePassword() {
        val form = mutable.value
        if (!form.busy) mutable.value = form.copy(passwordVisible = !form.passwordVisible)
    }

    fun submit() {
        val form = mutable.value
        if (form.busy || form.retrySeconds > 0) return
        val email = form.email.trim()
        val emailError = signInEmailError(email)?.reason
        if (emailError != null || form.password.isEmpty()) {
            mutable.value = form.copy(email = email, phase = SignInPhase.InvalidFields,
                emailError = emailError, passwordError = form.password.isEmpty())
            return
        }
        mutable.value = form.copy(
            email = email, phase = SignInPhase.SigningIn, emailError = null, passwordError = false,
        )
        request = viewModelScope.launch {
            val result = grant(email, form.password)
            currentCoroutineContext().ensureActive()
            when (result) {
                is DomainResult.Success -> mutable.value = SignInState(phase = SignInPhase.SignedIn)
                is DomainResult.Failure -> showFailure(result.error)
            }
        }
    }

    private fun showFailure(error: DomainError) {
        val phase = failurePhase(error)
        val form = mutable.value
        mutable.value = if (phase == SignInPhase.EmailNotConfirmed) {
            SignInState(email = form.email, phase = phase)
        } else form.copy(phase = phase)
        if (error is DomainError.RateLimited) {
            error.retryAfter?.inWholeMilliseconds?.takeIf { it > 0 }?.let(::countdown)
        }
    }

    private fun countdown(milliseconds: Long) {
        timer?.cancel()
        val started = now()
        timer = viewModelScope.launch {
            while (true) {
                val left = (milliseconds - (now() - started)).coerceAtLeast(0)
                mutable.value = mutable.value.copy(retrySeconds = left / SECOND + if (left % SECOND == 0L) 0 else 1)
                if (left == 0L) break
                delay((left - 1) % SECOND + 1)
            }
        }
    }

    fun prepareConfirmation(): Boolean {
        val form = mutable.value
        if (form.phase != SignInPhase.EmailNotConfirmed) return false
        confirmation.begin(PendingConfirmation(form.email))
        mutable.value = SignInState(email = form.email)
        return true
    }

    fun showRecoveryNotice(visible: Boolean) {
        val form = mutable.value
        if (!form.busy) mutable.value = form.copy(recoveryNotice = visible)
    }

    fun clear() {
        request?.cancel()
        timer?.cancel()
        mutable.value = SignInState(phase = sessionPhase())
    }

    private companion object {
        const val SECOND = 1000L
    }
}

private fun failurePhase(error: DomainError): SignInPhase = when (error) {
    DomainError.InvalidCredentials -> SignInPhase.InvalidCredentials
    DomainError.EmailNotConfirmed -> SignInPhase.EmailNotConfirmed
    DomainError.SignInProfileUnavailable -> SignInPhase.ProfileUnavailable
    DomainError.Network -> SignInPhase.Offline
    DomainError.Timeout -> SignInPhase.TimedOut
    is DomainError.RateLimited -> SignInPhase.RateLimited
    is DomainError.SessionUnavailable -> when (error.reason) {
        SessionFailure.EXPIRED -> SignInPhase.Expired
        SessionFailure.REVOKED -> SignInPhase.Revoked
        SessionFailure.MISSING -> SignInPhase.Failed
    }
    else -> SignInPhase.Failed
}
