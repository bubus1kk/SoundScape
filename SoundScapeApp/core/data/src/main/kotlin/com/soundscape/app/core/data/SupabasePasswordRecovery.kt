package com.soundscape.app.core.data

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.SessionFailure
import com.soundscape.app.core.domain.usecase.PasswordRecovery
import com.soundscape.app.core.domain.usecase.RecoveryAttempt
import com.soundscape.app.core.network.PasswordChange
import com.soundscape.app.core.network.RecoveryEmail
import com.soundscape.app.core.network.SessionApi
import com.soundscape.app.core.network.SessionCredential
import com.soundscape.app.core.network.VerificationGrant
import dagger.Lazy
import java.net.HttpURLConnection.HTTP_OK
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

@Singleton
class SupabasePasswordRecovery @Inject constructor(
    private val api: Lazy<SessionApi>,
    private val remote: RemoteCall,
    private val ordinary: SessionState,
) : PasswordRecovery {
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun open(email: String): RecoveryAttempt =
        SupabaseRecoveryAttempt(email, api, remote, ordinary, cleanupScope)
}

private class RecoveryCredential(
    val owner: UUID,
    val bearer: SessionCredential,
    private val started: Long,
    private val ttlMillis: Long,
) {
    fun remainingMillis() = ttlMillis - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
}

private class SupabaseRecoveryAttempt(
    private val email: String,
    private val api: Lazy<SessionApi>,
    private val remote: RemoteCall,
    ordinary: SessionState,
    private val cleanup: CoroutineScope,
) : RecoveryAttempt {
    private val identity = ordinary.signInIdentity
    private val initialIdentity = identity.value
    private val operation = Mutex()
    private val lock = Any()
    private val ended = MutableStateFlow(false)
    override val invalidated = ended.asStateFlow()
    private var credential: RecoveryCredential? = null
    private var expiry: Job? = null
    private val lifetime = SupervisorJob()

    init {
        cleanup.launch(lifetime) {
            identity.first { it != initialIdentity }
            close()
        }
    }

    override suspend fun sendCode(): DomainResult<Unit> = runOperation(unverified = true) {
        val result = remote.executeEmpty { api.get().recover(RecoveryEmail(email)) }
        if (open) result else recoveryExpired()
    }

    override suspend fun verify(code: String): DomainResult<Unit> = runOperation(unverified = true) {
        // Finish processing a returned credential even if the UI has already closed the attempt.
        withContext(NonCancellable) {
            val result = remote.executeStatus({ api.get().verify(VerificationGrant("recovery", email, code)) }) {
                    status, tokens ->
                require(status == HTTP_OK)
                require(tokens.access.isNotBlank() && tokens.refresh.isNotBlank() && tokens.expiresIn > 0)
                require(tokens.user.email.equals(email, ignoreCase = true))
                RecoveryCredential(
                    tokens.user.id.toUuid(), SessionCredential(tokens.access), System.nanoTime(),
                    TimeUnit.SECONDS.toMillis(tokens.expiresIn),
                )
            }
            result.flatMap(::install)
        }
    }

    private fun install(verified: RecoveryCredential): DomainResult<Unit> {
        val accepted = synchronized(lock) {
            if (!open || credential != null) {
                false
            } else {
                credential = verified
                expiry = cleanup.launch(lifetime) {
                    delay(verified.remainingMillis())
                    close()
                }
                true
            }
        }
        if (!accepted) release(verified)
        return if (accepted) DomainResult.Success(Unit) else recoveryExpired()
    }

    override suspend fun changePassword(password: String): DomainResult<Unit> = runOperation {
        val recorded = synchronized(lock) { credential?.takeIf { it.remainingMillis() > 0 } }
        if (recorded == null) {
            close()
            return@runOperation recoveryExpired()
        }
        val result = remote.execute({ api.get().changePassword(PasswordChange(password), recorded.bearer) }) {
            require(it.id.toUuid() == recorded.owner)
        }
        when {
            !open || recorded.remainingMillis() <= 0 -> recoveryExpired()
            result is DomainResult.Success -> finish(recorded)
            result is DomainResult.Failure && result.error == DomainError.Forbidden -> {
                close()
                recoveryExpired()
            }
            else -> result
        }
    }

    private suspend fun finish(recorded: RecoveryCredential): DomainResult<Unit> = withContext(NonCancellable) {
        val owned = takeCredential()
        if (owned !== recorded) {
            recoveryExpired()
        } else {
            logout(recorded)
            // A logout failure does not undo an acknowledged password update.
            if (identity.value == initialIdentity) DomainResult.Success(Unit) else recoveryExpired()
        }
    }

    override fun close() {
        val previous = takeCredential()
        if (previous != null) release(previous)
    }

    private fun takeCredential(): RecoveryCredential? = synchronized(lock) {
        ended.value = true
        expiry?.cancel()
        expiry = null
        lifetime.cancel()
        credential.also { credential = null }
    }

    private fun release(session: RecoveryCredential) {
        cleanup.launch { logout(session) }
    }

    private suspend fun logout(session: RecoveryCredential) =
        remote.executeEmpty { api.get().logout(session.bearer) }

    private val open get() = !ended.value && identity.value == initialIdentity

    private suspend fun runOperation(
        unverified: Boolean = false, block: suspend () -> DomainResult<Unit>,
    ): DomainResult<Unit> {
        if (!open || !operation.tryLock()) return recoveryExpired()
        return try {
            if (unverified && synchronized(lock) { credential != null }) recoveryExpired() else block()
        } finally {
            operation.unlock()
        }
    }
}

private fun recoveryExpired() = DomainResult.Failure(DomainError.SessionUnavailable(SessionFailure.EXPIRED))
