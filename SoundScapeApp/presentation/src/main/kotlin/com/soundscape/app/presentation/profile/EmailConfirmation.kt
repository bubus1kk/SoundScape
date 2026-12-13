package com.soundscape.app.presentation.profile

import com.soundscape.app.core.domain.model.AccountSession
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.EmailVerificationProof
import com.soundscape.app.core.domain.model.EmailVerificationPurpose
import com.soundscape.app.core.domain.repository.AccountRepository
import com.soundscape.app.core.domain.usecase.ManageAccountUseCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal const val CODE_SIZE = 6
private const val SECOND = 1000L
private const val COOLDOWN = 60 * SECOND

enum class ConfirmationExit { Edit, Login, Finished }

enum class ConfirmationPhase { Waiting, Checking, Sending, Sent, Invalid, Limited, Offline, Failed, Profile, Done }

data class ConfirmationState(
    val email: String = "",
    val code: String = "",
    val seconds: Long = 0,
    val phase: ConfirmationPhase = ConfirmationPhase.Waiting,
) {
    val busy get() = phase == ConfirmationPhase.Checking || phase == ConfirmationPhase.Sending
    val editable get() = email.isNotEmpty() && !busy && phase != ConfirmationPhase.Profile
    val ready get() = editable && code.length == CODE_SIZE
    override fun toString() = "ConfirmationState($phase)"
}

/** Owned by the registration back stack entry. No saved state or route arguments. */
class EmailConfirmation internal constructor(
    private val account: AccountRepository,
    private val scope: CoroutineScope,
    private val now: () -> Long,
) {
    private val actions = ManageAccountUseCase(account)
    private val mutable = MutableStateFlow(ConfirmationState())
    val state = mutable.asStateFlow()
    private var request: Job? = null
    private var timer: Job? = null
    private var deadline = 0L
    private var verified: AccountSession.Active? = null

    fun begin(pending: PendingConfirmation) {
        clear()
        mutable.value = ConfirmationState(email = pending.email)
        pending.sentAt?.let { countdown(it + COOLDOWN) }
    }

    private fun countdown(until: Long) {
        timer?.cancel()
        deadline = until
        timer = scope.launch {
            while (true) {
                val left = (deadline - now()).coerceAtLeast(0)
                mutable.value = mutable.value.copy(seconds = (left + SECOND - 1) / SECOND)
                if (left == 0L) break
                delay((left - 1) % SECOND + 1)
            }
        }
    }

    fun edit(input: String) {
        val form = mutable.value
        if (form.editable) {
            val digits = input.filter { it in '0'..'9' }.take(CODE_SIZE)
            mutable.value = form.copy(code = digits, phase = ConfirmationPhase.Waiting)
        }
    }

    fun resend() {
        val form = mutable.value
        if (!form.editable || now() < deadline || account.session.value is AccountSession.Active) return
        mutable.value = form.copy(phase = ConfirmationPhase.Sending)
        request = scope.launch {
            val result = actions.resendSignup(form.email)
            currentCoroutineContext().ensureActive()
            when (result) {
                is DomainResult.Success -> {
                    mutable.value = form.copy(code = "", phase = ConfirmationPhase.Sent)
                    countdown(now() + COOLDOWN)
                }
                is DomainResult.Failure -> fail(result.error)
            }
        }
    }

    fun verify() {
        val form = mutable.value
        if (!form.ready || account.session.value is AccountSession.Active) return
        mutable.value = form.copy(phase = ConfirmationPhase.Checking)
        request = scope.launch {
            val proof = EmailVerificationProof.Code(form.email, form.code)
            val result = actions.verify(EmailVerificationPurpose.SIGN_UP, proof)
            currentCoroutineContext().ensureActive()
            when (result) {
                is DomainResult.Failure -> fail(result.error)
                is DomainResult.Success -> {
                    verified = result.value as? AccountSession.Active
                    mutable.value = mutable.value.copy(code = "")
                    loadProfile()
                }
            }
        }
    }

    fun retryProfile() {
        if (mutable.value.phase == ConfirmationPhase.Profile) {
            mutable.value = mutable.value.copy(phase = ConfirmationPhase.Checking)
            request = scope.launch { loadProfile() }
        }
    }

    private suspend fun loadProfile() {
        val owner = verified?.userId
        val profile = (account.currentUser() as? DomainResult.Success)?.value
        currentCoroutineContext().ensureActive()
        val active = account.session.value as? AccountSession.Active
        when {
            owner == null || active?.userId != owner -> clear()
            profile?.id != owner -> mutable.value = mutable.value.copy(phase = ConfirmationPhase.Profile)
            else -> {
                timer?.cancel()
                verified = null
                mutable.value = ConfirmationState(phase = ConfirmationPhase.Done)
            }
        }
    }

    private fun fail(error: DomainError) {
        val phase = when (error) {
            is DomainError.RateLimited -> {
                countdown(maxOf(deadline, now() + (error.retryAfter?.inWholeMilliseconds ?: COOLDOWN)))
                ConfirmationPhase.Limited
            }
            DomainError.Network, DomainError.Timeout -> ConfirmationPhase.Offline
            is DomainError.Validation -> ConfirmationPhase.Invalid
            else -> ConfirmationPhase.Failed
        }
        mutable.value = mutable.value.copy(phase = phase)
    }

    fun clear() {
        timer?.cancel()
        request?.cancel()
        verified = null
        deadline = 0L
        mutable.value = ConfirmationState()
    }
}
