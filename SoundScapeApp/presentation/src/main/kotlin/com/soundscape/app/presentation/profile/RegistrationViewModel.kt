package com.soundscape.app.presentation.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.soundscape.app.core.domain.model.AccountSession
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.RegistrationStatus
import com.soundscape.app.core.domain.repository.AccountRepository
import com.soundscape.app.core.domain.usecase.ManageAccountUseCase
import com.soundscape.app.core.domain.usecase.registrationEmailError
import com.soundscape.app.core.domain.usecase.validRegistrationLength
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

enum class RegistrationPhase { Editing, Invalid, Submitting, ConfirmationRequired, NetworkError, RateLimited, Failed }

enum class RegistrationField { Email, Password, Repeat }

data class RegistrationState(
    val email: String = "",
    val password: String = "",
    val repeat: String = "",
    val errors: Set<RegistrationField> = emptySet(),
    val phase: RegistrationPhase = RegistrationPhase.Editing,
    val visible: Boolean = false,
    val locked: Boolean = false,
) {
    override fun toString() = "RegistrationState($phase)"
}

class PendingConfirmation(val email: String, val sentAt: Long? = null) {
    val route = "profile/confirm-email"
}

@HiltViewModel
class RegistrationViewModel internal constructor(
    private val account: AccountRepository,
    private val now: () -> Long,
) : ViewModel() {
    @Inject constructor(account: AccountRepository) : this(account, android.os.SystemClock::elapsedRealtime)

    val confirmation = EmailConfirmation(account, viewModelScope, now)
    private val useCase = ManageAccountUseCase(account)
    private val mutable = MutableStateFlow(RegistrationState())
    val state = mutable.asStateFlow()
    private var request: Job? = null
    private var pending: PendingConfirmation? = null

    init {
        viewModelScope.launch {
            account.session.drop(1).collect { clearForm() }
        }
    }

    fun edit(field: RegistrationField, text: String) {
        val old = mutable.value
        if (old.locked) return
        val changed = when (field) {
            RegistrationField.Email -> old.copy(email = text)
            RegistrationField.Password -> old.copy(password = text)
            RegistrationField.Repeat -> old.copy(repeat = text)
        }
        mutable.value = changed.copy(
            errors = old.errors - field,
            phase = RegistrationPhase.Editing,
        )
    }

    fun toggleVisibility() {
        val old = mutable.value
        if (!old.locked) mutable.value = old.copy(visible = !old.visible)
    }

    fun submit(allowRequest: Boolean) {
        val form = mutable.value
        if (form.locked || account.session.value is AccountSession.Active) return
        val errors = buildSet {
            if (registrationEmailError(form.email) != null) add(RegistrationField.Email)
            if (!validRegistrationLength(form.password)) add(RegistrationField.Password)
            if (form.repeat.isEmpty() || form.repeat != form.password) add(RegistrationField.Repeat)
        }
        if (errors.isNotEmpty()) {
            mutable.value = form.copy(errors = errors, phase = RegistrationPhase.Invalid)
        } else if (allowRequest) {
            mutable.value = form.copy(
                locked = true, visible = false, errors = emptySet(), phase = RegistrationPhase.Submitting,
            )
            request = viewModelScope.launch {
                val result = useCase.register(form.email, form.password)
                currentCoroutineContext().ensureActive()
                handle(result)
            }
        }
    }

    private suspend fun handle(result: DomainResult<RegistrationStatus>) {
        val form = mutable.value.copy(locked = false)
        val error = (result as? DomainResult.Failure)?.error
        when {
            result == DomainResult.Success(RegistrationStatus.CONFIRMATION_REQUIRED) -> {
                pending = PendingConfirmation(form.email.trim(), now())
                mutable.value = RegistrationState(phase = RegistrationPhase.ConfirmationRequired, locked = true)
            }
            error is DomainError.RateLimited -> {
                mutable.value = form.copy(phase = RegistrationPhase.RateLimited, locked = true)
                delay(error.retryAfter?.inWholeMilliseconds ?: 0L)
                mutable.value = mutable.value.copy(locked = false)
            }
            error is DomainError.Validation && error.field in setOf("password", "email") -> {
                val field = if (error.field == "password") RegistrationField.Password else RegistrationField.Email
                mutable.value = form.copy(errors = setOf(field), phase = RegistrationPhase.Invalid)
            }
            error == DomainError.Network || error == DomainError.Timeout ->
                mutable.value = form.copy(phase = RegistrationPhase.NetworkError)
            else -> mutable.value = form.copy(phase = RegistrationPhase.Failed)
        }
    }

    fun takeConfirmation(): PendingConfirmation? = pending.also { pending = null }

    fun clearForm() {
        request?.cancel()
        pending = null
        mutable.value = RegistrationState()
    }
}
