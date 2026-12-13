package com.soundscape.app.presentation.profile

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.usecase.PasswordRecovery
import com.soundscape.app.core.domain.usecase.RecoverPasswordUseCase
import com.soundscape.app.core.domain.usecase.RecoveryAttempt
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

enum class RecoveryStage { Email, Code, Password, Success, Uncertain }
enum class RecoveryOperation { Send, Verify, Save }
enum class RecoveryNotice { Offline, Timeout, Limited, Failed, Expired, InvalidCode }

enum class RecoveryEdit(val stage: RecoveryStage) {
    Email(RecoveryStage.Email), Code(RecoveryStage.Code), Password(RecoveryStage.Password),
    Repeated(RecoveryStage.Password), PasswordVisibility(RecoveryStage.Password),
    RepeatedVisibility(RecoveryStage.Password),
}

data class RecoveryState(
    val stage: RecoveryStage = RecoveryStage.Email,
    val email: String = "",
    val code: String = "",
    val password: String = "",
    val repeated: String = "",
    val passwordVisible: Boolean = false,
    val repeatedVisible: Boolean = false,
    val seconds: Long = 0,
    val operation: RecoveryOperation? = null,
    val notice: RecoveryNotice? = null,
    val fieldError: DomainError.Validation? = null,
) {
    val busy get() = operation != null
    override fun toString() = "RecoveryState($stage, $operation, $notice)"
}

@HiltViewModel
class RecoveryViewModel internal constructor(
    recovery: PasswordRecovery,
    private val now: () -> Long,
) : ViewModel() {
    @Inject constructor(recovery: PasswordRecovery) : this(recovery, SystemClock::elapsedRealtime)

    private val useCase = RecoverPasswordUseCase(recovery)
    private val mutable = MutableStateFlow(RecoveryState())
    val state = mutable.asStateFlow()
    private var attempt: RecoveryAttempt? = null
    private var request: Job? = null
    private var observer: Job? = null
    private val cooldown = RecoveryCooldown(viewModelScope, now) { seconds ->
        mutable.value = mutable.value.copy(seconds = seconds)
    }
    private var initialized = false

    fun prefill(address: String) {
        if (!initialized) {
            initialized = true
            edit(RecoveryEdit.Email, address)
        }
    }

    fun edit(field: RecoveryEdit, value: String = "") {
        val form = mutable.value
        if (form.busy || form.stage != field.stage) return
        if (field == RecoveryEdit.Email && form.email != value) discardAttempt()
        mutable.value = form.withEdit(field, value)
    }

    fun send() {
        val form = mutable.value
        if (form.busy || cooldown.blocked || form.stage !in sendStages) return
        val current = attempt ?: when (val result = useCase.open(form.email)) {
            is DomainResult.Failure -> {
                mutable.value = form.copy(fieldError = result.error as? DomainError.Validation)
                return
            }
            is DomainResult.Success -> result.value.also { active ->
                attempt = active
                observer = viewModelScope.launch {
                    active.invalidated.first { it }
                    if (attempt === active && !mutable.value.busy) editAddress(RecoveryNotice.Expired)
                }
            }
        }
        val started = now()
        run(current, RecoveryOperation.Send, current::sendCode) {
            mutable.value = RecoveryState(stage = RecoveryStage.Code, email = form.email.trim())
            cooldown.until(started + COOLDOWN)
        }
    }

    fun verify() {
        val form = mutable.value
        val current = attempt ?: return
        if (form.busy || form.stage != RecoveryStage.Code) return
        run(current, RecoveryOperation.Verify, { useCase.verify(current, form.code) }) {
            mutable.value = RecoveryState(stage = RecoveryStage.Password, email = form.email)
        }
    }

    fun save() {
        val form = mutable.value
        val current = attempt ?: return
        if (form.busy || form.stage != RecoveryStage.Password) return
        run(current, RecoveryOperation.Save, { useCase.changePassword(current, form.password, form.repeated) }) {
            discardAttempt()
            mutable.value = RecoveryState(stage = RecoveryStage.Success)
        }
    }

    fun editAddress(notice: RecoveryNotice? = null) {
        val form = mutable.value
        discardAttempt()
        mutable.value = RecoveryState(email = form.email, seconds = form.seconds, notice = notice)
    }

    fun cancel() {
        discardAttempt()
        cooldown.clear()
        mutable.value = RecoveryState()
    }

    override fun onCleared() = cancel()

    private fun run(
        current: RecoveryAttempt,
        operation: RecoveryOperation,
        call: suspend () -> DomainResult<Unit>,
        success: () -> Unit,
    ) {
        mutable.value = mutable.value.copy(operation = operation, fieldError = null, notice = null)
        request = viewModelScope.launch {
            val result = call()
            if (attempt !== current) return@launch
            request = null
            when (result) {
                is DomainResult.Success -> success()
                is DomainResult.Failure -> if (current.invalidated.value) editAddress(RecoveryNotice.Expired)
                    else showFailure(operation, result.error)
            }
        }
    }

    private fun showFailure(operation: RecoveryOperation, error: DomainError) {
        val form = mutable.value.copy(operation = null)
        when {
            error is DomainError.SessionUnavailable || error == DomainError.Unauthenticated ->
                editAddress(RecoveryNotice.Expired)
            operation == RecoveryOperation.Save && error in ambiguousSave -> {
                discardAttempt()
                mutable.value = RecoveryState(stage = RecoveryStage.Uncertain, email = form.email)
            }
            error is DomainError.Validation -> {
                mutable.value = if (error.field == "proof") form.copy(notice = RecoveryNotice.InvalidCode)
                    else form.copy(fieldError = error)
            }
            else -> {
                mutable.value = form.copy(notice = error.notice())
                if (error is DomainError.RateLimited) {
                    cooldown.until(now() + (error.retryAfter?.inWholeMilliseconds ?: COOLDOWN))
                } else if (operation == RecoveryOperation.Send && error == DomainError.Timeout) {
                    cooldown.until(now() + COOLDOWN)
                }
            }
        }
    }

    private fun discardAttempt() {
        val previous = attempt
        attempt = null
        request?.cancel()
        observer?.cancel()
        request = null
        observer = null
        previous?.close()
    }

    private companion object {
        val sendStages = setOf(RecoveryStage.Email, RecoveryStage.Code)
        val ambiguousSave = setOf(DomainError.Network, DomainError.Timeout, DomainError.Server, DomainError.Unexpected)
    }
}

private fun DomainError.notice() = when (this) {
    is DomainError.RateLimited -> RecoveryNotice.Limited
    DomainError.Network -> RecoveryNotice.Offline
    DomainError.Timeout -> RecoveryNotice.Timeout
    else -> RecoveryNotice.Failed
}

private fun RecoveryState.withEdit(field: RecoveryEdit, value: String): RecoveryState {
    val form = when (field) {
        RecoveryEdit.Email -> copy(email = value)
        RecoveryEdit.Code -> copy(code = value.filter { it in '0'..'9' }.take(CODE_SIZE))
        RecoveryEdit.Password -> copy(password = value)
        RecoveryEdit.Repeated -> copy(repeated = value)
        RecoveryEdit.PasswordVisibility -> copy(passwordVisible = !passwordVisible)
        RecoveryEdit.RepeatedVisibility -> copy(repeatedVisible = !repeatedVisible)
    }
    return if (field == RecoveryEdit.PasswordVisibility || field == RecoveryEdit.RepeatedVisibility) form
    else form.copy(fieldError = null, notice = null)
}

private const val SECOND = 1_000L
private const val COOLDOWN = 60 * SECOND

private class RecoveryCooldown(
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val tick: (Long) -> Unit,
) {
    private var deadline = 0L
    private var timer: Job? = null
    val blocked get() = now() < deadline

    fun until(until: Long) {
        deadline = maxOf(deadline, until)
        timer?.cancel()
        timer = scope.launch {
            do {
                val left = (deadline - now()).coerceAtLeast(0)
                tick((left + SECOND - 1) / SECOND)
                if (left > 0) delay((left - 1) % SECOND + 1)
            } while (left > 0)
        }
    }

    fun clear() {
        timer?.cancel()
        deadline = 0
    }
}
