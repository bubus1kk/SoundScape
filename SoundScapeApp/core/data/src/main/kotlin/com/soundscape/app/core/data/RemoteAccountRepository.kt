package com.soundscape.app.core.data

import com.soundscape.app.core.data.offline.OfflineAccountData
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

import com.soundscape.app.core.domain.model.AccountDeletionStatus
import com.soundscape.app.core.domain.model.AccountSession
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.EmailVerificationProof
import com.soundscape.app.core.domain.model.EmailVerificationPurpose
import com.soundscape.app.core.domain.model.RegistrationStatus
import com.soundscape.app.core.domain.repository.AccountRepository
import com.soundscape.app.core.network.AuthTokens
import com.soundscape.app.core.network.AuthUser
import com.soundscape.app.core.network.DeleteAccountRequest
import com.soundscape.app.core.network.PasswordChange
import com.soundscape.app.core.network.PasswordGrant
import com.soundscape.app.core.network.RecoveryEmail
import com.soundscape.app.core.network.SessionApi
import com.soundscape.app.core.network.VerificationGrant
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
        val ticket = profileSession.storage.startSignIn()
        return remote.execute({ api.get().register(PasswordGrant(email, password)) }) { body ->
            if ("access_token" in body || "refresh_token" in body) {
                toSession(json.decodeFromJsonElement(AuthTokens.serializer(), body))
            } else {
                UUID.fromString(json.decodeFromJsonElement(AuthUser.serializer(), body).id)
                null
            }
        }.flatMap { tokens ->
            if (tokens == null) DomainResult.Success(RegistrationStatus.CONFIRMATION_REQUIRED)
            else profileSession.storage.completeSignIn(ticket, tokens).map { RegistrationStatus.SIGNED_IN }
        }
    }

    override suspend fun verifyEmail(
        purpose: EmailVerificationPurpose, proof: EmailVerificationProof,
    ): DomainResult<AccountSession> {
        val type = when (purpose) {
            EmailVerificationPurpose.SIGN_UP -> if (proof is EmailVerificationProof.Code) "email" else "signup"
            EmailVerificationPurpose.RECOVERY -> "recovery"
        }
        val grant = when (proof) {
            is EmailVerificationProof.Code -> VerificationGrant(type, email = proof.email, token = proof.code)
            is EmailVerificationProof.LinkHash -> VerificationGrant(type, tokenHash = proof.tokenHash)
        }
        val ticket = profileSession.storage.startSignIn()
        return remote.execute({ api.get().verify(grant) }, ::toSession).flatMap {
            profileSession.storage.completeSignIn(ticket, it).map { bound ->
                AccountSession.Active(bound.tokens.id, bound.role)
            }
        }
    }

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
