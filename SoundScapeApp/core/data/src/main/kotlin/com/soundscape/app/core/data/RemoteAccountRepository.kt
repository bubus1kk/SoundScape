package com.soundscape.app.core.data

import com.soundscape.app.core.data.offline.OfflineAccountData
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

import com.soundscape.app.core.domain.model.AccountDeletionStatus
import com.soundscape.app.core.domain.model.AccountSession
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.EmailVerificationProof
import com.soundscape.app.core.domain.model.EmailVerificationPurpose
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.RegistrationStatus
import com.soundscape.app.core.domain.repository.AccountRepository
import com.soundscape.app.core.network.AuthUser
import com.soundscape.app.core.network.DeleteAccountRequest
import com.soundscape.app.core.network.PasswordChange
import com.soundscape.app.core.network.PasswordGrant
import com.soundscape.app.core.network.RecoveryEmail
import com.soundscape.app.core.network.SessionApi
import com.soundscape.app.core.network.VerificationGrant
import com.soundscape.app.core.network.ResendSignup
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import dagger.Lazy
import java.util.UUID
import javax.inject.Inject
import kotlinx.serialization.json.Json

/** Connects email account lifecycle operations to the shared encrypted session. */
class RemoteAccountRepository @Inject constructor(
    private val api: Lazy<SessionApi>,
    private val remote: RemoteCall,
    private val profileSession: SupabaseProfileSession,
    private val json: Json,
    private val authorization: SessionAuthorization,
    private val offlineData: OfflineAccountData? = null,
) : AccountRepository {
    override val session = profileSession.storage.accountSession

    override suspend fun currentUser() = profileSession.currentUser()

    override suspend fun signIn(email: String, password: String) = profileSession.signIn(email, password)

    override suspend fun register(email: String, password: String): DomainResult<RegistrationStatus> {
        return remote.executeStatus({ api.get().register(PasswordGrant(email, password)) }) { status, body ->
            require(status == java.net.HttpURLConnection.HTTP_OK && "access_token" !in body &&
                "refresh_token" !in body && "session" !in body)
            UUID.fromString(json.decodeFromJsonElement(AuthUser.serializer(), body).id)
            RegistrationStatus.CONFIRMATION_REQUIRED
        }
    }

    override suspend fun verifyEmail(
        purpose: EmailVerificationPurpose, proof: EmailVerificationProof,
    ): DomainResult<AccountSession> {
        if (purpose == EmailVerificationPurpose.RECOVERY) {
            return DomainResult.Failure(DomainError.Validation("purpose", "use_recovery_flow"))
        }
        val type = if (proof is EmailVerificationProof.Code) "email" else "signup"
        val grant = when (proof) {
            is EmailVerificationProof.Code -> VerificationGrant(type, email = proof.email, token = proof.code)
            is EmailVerificationProof.LinkHash -> VerificationGrant(type, tokenHash = proof.tokenHash)
        }
        val ticket = profileSession.storage.startSignIn()
        return remote.executeStatus({ api.get().verify(grant) }) { status, tokens ->
            require(status == HTTP_OK)
            if (proof is EmailVerificationProof.Code) {
                require(tokens.user.email.equals(proof.email, ignoreCase = true))
            }
            toSession(tokens)
        }.flatMap {
            currentCoroutineContext().ensureActive()
            profileSession.storage.completeSignIn(ticket, it).map { bound ->
                AccountSession.Active(bound.tokens.id, bound.role)
            }
        }
    }

    override suspend fun resendSignup(email: String) =
        remote.executeEmpty { api.get().resend(ResendSignup(email, "signup")) }

    override suspend fun recover(email: String) = remote.executeEmpty { api.get().recover(RecoveryEmail(email)) }

    override suspend fun changePassword(password: String): DomainResult<Unit> =
        profileSession.authorized { credential ->
            remote.execute({ api.get().changePassword(PasswordChange(password), credential) }) {
                UUID.fromString(it.id)
                Unit
            }
        }

    override suspend fun refresh() = authorization.refresh()

    override suspend fun logout() = authorization.logout()

    override suspend fun deleteAccount(): DomainResult<AccountDeletionStatus> =
        profileSession.storage.withSession { session ->
            authorization.request(session, retryAuth = false) { credential ->
                remote.executeStatus({ api.get().deleteAccount(DeleteAccountRequest(true), credential) }) { code, dto ->
                    val status = AccountDeletionStatus.valueOf(dto.status)
                    require(code == if (status == AccountDeletionStatus.PENDING) HTTP_ACCEPTED else HTTP_OK)
                    status
                }
            }.also {
                if (it is DomainResult.Success) withContext(NonCancellable) {
                    profileSession.storage.clear(session)
                    if (it.value == AccountDeletionStatus.DELETED) offlineData?.purge(session.tokens.id)
                }
            }
        }
}

internal inline fun <T, R> DomainResult<T>.flatMap(transform: (T) -> DomainResult<R>): DomainResult<R> = when (this) {
    is DomainResult.Failure -> this
    is DomainResult.Success -> transform(value)
}

internal inline fun <T, R> DomainResult<T>.map(transform: (T) -> R): DomainResult<R> =
    flatMap { DomainResult.Success(transform(it)) }

private const val HTTP_OK = 200
private const val HTTP_ACCEPTED = 202
