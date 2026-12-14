package com.soundscape.app.core.data

import android.content.Context
import com.soundscape.app.core.domain.model.AccountRole
import com.soundscape.app.core.domain.model.AccountSession
import com.soundscape.app.core.domain.model.SessionFailure
import com.soundscape.app.core.network.OwnProfileDto
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.UserProfile
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.network.AccessTokenProvider
import com.soundscape.app.core.network.AuthTokens
import com.soundscape.app.core.network.NetworkConfig
import com.soundscape.app.core.network.PasswordGrant
import com.soundscape.app.core.network.ProfileApi
import com.soundscape.app.core.network.RefreshGrant
import com.soundscape.app.core.network.SessionApi
import com.soundscape.app.core.network.SessionCredential
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

private const val REFRESH_MARGIN_SECONDS = 60
private const val KEY_ALIAS = "soundscape.profile.session"
private const val KEY_STORE = "AndroidKeyStore"
private const val IV_BYTES = 12
private const val TAG_BITS = 128

class StoredSession internal constructor(val id: UUID, val access: String, val refresh: String, val expiresAt: Long) {
    fun usable() = expiresAt > nowSeconds() + REFRESH_MARGIN_SECONDS
}

private fun nowSeconds() = java.time.Instant.now().epochSecond

/** Implements the legacy session entry points using the shared account state. */
@Singleton
class SupabaseProfileSession @Inject constructor(
    private val api: Lazy<SessionApi>,
    private val profileApi: Lazy<ProfileApi>,
    private val remote: RemoteCall,
    internal val storage: SessionState,
    private val authorization: SessionAuthorization,
) : ProfileSession, AccessTokenProvider {
    override val accountId = storage.accountId
    override val signInIdentity = storage.signInIdentity

    override suspend fun restore() = storage.restore()

    override fun currentAccessToken(): String? = storage.current?.tokens?.takeIf { it.usable() }?.access

    override suspend fun currentUser(): DomainResult<UserProfile?> {
        restore()
        val session = storage.current ?: return DomainResult.Success(null)
        return readUser(session, checkAuth = true)
    }

    override suspend fun signIn(email: String, password: String): DomainResult<UserProfile> {
        val ticket = storage.startSignIn()
        return remote.execute({ api.get().signIn(PasswordGrant(email, password)) }) { response ->
            require(response.user.email?.equals(email, ignoreCase = true) != false)
            toSession(response)
        }.flatMap { tokens -> finishPasswordSignIn(ticket, tokens) }
    }

    private suspend fun finishPasswordSignIn(ticket: Any, tokens: StoredSession): DomainResult<UserProfile> {
        val credential = SessionCredential(tokens.access)
        val profile = remote.execute({ profileApi.get().own(JsonObject(emptyMap()), credential) }) {
            it.toProfile(tokens.id) to AccountRole.valueOf(it.role)
        }
        return when (profile) {
            is DomainResult.Success -> {
                val (user, role) = profile.value
                storage.completePasswordSignIn(ticket, tokens, role).map { user }
            }
            is DomainResult.Failure -> when (profile.error) {
                DomainError.Network, DomainError.Timeout, is DomainError.RateLimited -> profile
                else -> DomainResult.Failure(DomainError.SignInProfileUnavailable)
            }
        }
    }

    internal suspend fun readUser(id: UUID): DomainResult<UserProfile> =
        storage.withSession(id) { readUser(it, checkAuth = false) }

    private suspend fun readUser(session: BoundSession, checkAuth: Boolean): DomainResult<UserProfile> =
        authorization.request(session, retryAuth = true) { credential ->
            val auth = if (checkAuth) remote.execute({ api.get().user(credential) }) {
                require(it.id.toUuid() == session.tokens.id)
            } else DomainResult.Success(Unit)
            auth.flatMap {
                remote.execute({ profileApi.get().own(JsonObject(emptyMap()), credential) }) {
                    it.toProfile(session.tokens.id) to AccountRole.valueOf(it.role)
                }
            }
        }.flatMap { (profile, role) -> storage.updateRole(session, role).map { profile } }

    override suspend fun privateEmail(id: UUID): DomainResult<String?> =
        authorized(id) { credential ->
            remote.execute({ api.get().user(credential) }) { user ->
                require(user.id.toUuid() == id)
                user.email?.takeUnless(String::isBlank)
            }
        }

    override suspend fun signOut() {
        authorization.logout()
    }

    internal suspend fun <T> authorized(
        id: UUID? = null, retryTransport: Boolean = false, request: suspend (SessionCredential) -> DomainResult<T>,
    ): DomainResult<T> = storage.withSession(id) {
        authorization.request(it, retryAuth = true, retryTransport = retryTransport, request = request)
    }

    internal suspend fun <T> optional(
        request: suspend (SessionCredential) -> DomainResult<T>,
    ): DomainResult<T> {
        restore()
        val session = storage.current
        return if (session == null) request(SessionCredential.Guest)
        else authorization.request(session, retryAuth = true, request = request)
    }
}

internal data class BoundSession(
    val tokens: StoredSession,
    val identity: UUID = UUID.randomUUID(),
    val role: AccountRole = AccountRole.USER,
)

/** Owns the locally persisted credential pair and its sign-in identity. */
@Singleton
class SessionState internal constructor(private val store: SessionStorage) {
    @Inject constructor(store: EncryptedSessionStore) : this(store as SessionStorage)

    private val mutex = Mutex()
    private val account = MutableStateFlow<UUID?>(null)
    internal val accountId = account.asStateFlow()
    private val signIn = MutableStateFlow<UUID?>(null)
    internal val signInIdentity = signIn.asStateFlow()
    private val state = MutableStateFlow<AccountSession>(AccountSession.Guest)
    internal val accountSession = state.asStateFlow()
    @Volatile internal var current: BoundSession? = null
        private set
    private var restored = false
    private var transition = Any()

    internal suspend fun restore() = mutex.withLock {
        if (!restored) {
            publish(withContext(Dispatchers.IO) { store.read() }?.let { BoundSession(it) }, AccountSession.Guest)
            restored = true
        }
    }

    internal suspend fun startSignIn(): Any {
        restore()
        return mutex.withLock { Any().also { transition = it } }
    }

    internal suspend fun completeSignIn(ticket: Any, tokens: StoredSession): DomainResult<BoundSession> =
        mutex.withLock {
            if (transition !== ticket) return@withLock unauthenticated()
            val session = BoundSession(tokens)
            install(session, AccountSession.Guest)
            DomainResult.Success(session)
        }

    internal suspend fun completePasswordSignIn(
        ticket: Any, tokens: StoredSession, role: AccountRole,
    ): DomainResult<Unit> = mutex.withLock {
        currentCoroutineContext().ensureActive()
        if (transition !== ticket) return@withLock unauthenticated()
        withContext(NonCancellable + Dispatchers.IO) {
            if (runCatching { store.write(tokens) }.isFailure) {
                DomainResult.Failure(DomainError.Unexpected)
            } else {
                publish(BoundSession(tokens, role = role), AccountSession.Guest)
                DomainResult.Success(Unit)
            }
        }
    }

    internal suspend fun updateRole(session: BoundSession, role: AccountRole): DomainResult<Unit> = mutex.withLock {
        val active = matching(session) ?: return@withLock unauthenticated()
        publish(active.copy(role = role), AccountSession.Guest)
        DomainResult.Success(Unit)
    }

    internal suspend fun clear(expected: BoundSession? = null): BoundSession? {
        restore()
        return mutex.withLock {
            val previous = current
            if (expected == null || matching(expected) != null) {
                if (expected == null) transition = Any()
                install(null, AccountSession.Guest)
                previous
            } else null
        }
    }

    internal suspend fun <T> withSession(
        id: UUID? = null, operation: suspend (BoundSession) -> DomainResult<T>,
    ): DomainResult<T> {
        restore()
        val session = current?.takeIf { id == null || it.tokens.id == id } ?: return unauthenticated()
        return operation(session)
    }

    internal fun matching(session: BoundSession) = current?.takeIf { it.identity === session.identity }

    internal suspend fun commitRefresh(
        latest: BoundSession, result: DomainResult<StoredSession>,
    ): DomainResult<String> = withContext(NonCancellable) {
        mutex.withLock {
            val active = matching(latest) ?: return@withLock unauthenticated()
            when (result) {
                is DomainResult.Success -> {
                    install(active.copy(tokens = result.value), AccountSession.Guest)
                    DomainResult.Success(result.value.access)
                }
                is DomainResult.Failure -> {
                    val error = result.error
                    if (error is DomainError.SessionUnavailable) install(null, error.reason.toSessionState())
                    result
                }
            }
        }
    }

    private suspend fun install(session: BoundSession?, signedOut: AccountSession) {
        withContext(NonCancellable + Dispatchers.IO) {
            runCatching { store.write(session?.tokens) }.onFailure { store.write(null) }
            publish(session, signedOut)
        }
    }

    private fun publish(session: BoundSession?, signedOut: AccountSession) {
        current = session
        state.value = session?.let { AccountSession.Active(it.tokens.id, it.role) } ?: signedOut
        account.value = session?.tokens?.id
        signIn.value = session?.identity
    }
}

/** Runs requests under a captured account and coordinates rotation of its refresh token. */
@Singleton
class SessionAuthorization @Inject constructor(
    private val api: Lazy<SessionApi>,
    private val remote: RemoteCall,
    private val storage: SessionState,
) {
    private val refreshMutex = Mutex()
    private val refreshScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var flight: RefreshFlight? = null

    internal suspend fun logout(): DomainResult<Unit> {
        val previous = storage.clear() ?: return DomainResult.Success(Unit)
        return remote.executeEmpty { api.get().logout(SessionCredential(previous.tokens.access)) }
    }

    internal suspend fun refresh(): DomainResult<AccountSession> = storage.withSession { session ->
        credential(session, rejected = session.tokens.access).flatMap {
            val active = storage.matching(session) ?: return@flatMap unauthenticated()
            DomainResult.Success(AccountSession.Active(active.tokens.id, active.role))
        }
    }

    internal suspend fun <T> request(
        session: BoundSession,
        retryAuth: Boolean,
        retryTransport: Boolean = false,
        request: suspend (SessionCredential) -> DomainResult<T>,
    ): DomainResult<T> {
        val afterAuth = credential(session).flatMap { token ->
            val first = attempt(session, token, request)
            if (retryAuth && (first as? DomainResult.Failure)?.error == DomainError.Unauthenticated) {
                credential(session, token).flatMap { attempt(session, it, request) }
            } else first
        }
        val result = if (retryTransport && afterAuth.isTransportFailure()) {
            credential(session).flatMap { attempt(session, it, request) }
        } else afterAuth
        return if (storage.matching(session) != null) result else {
            if (result is DomainResult.Failure && result.error is DomainError.SessionUnavailable) result
            else unauthenticated()
        }
    }

    private suspend fun <T> attempt(
        session: BoundSession, token: String, request: suspend (SessionCredential) -> DomainResult<T>,
    ): DomainResult<T> =
        if (storage.matching(session) != null) request(SessionCredential(token)) else unauthenticated()

    private suspend fun credential(session: BoundSession, rejected: String? = null): DomainResult<String> {
        val current = storage.matching(session) ?: return unauthenticated()
        return current.tokens.usableToken(rejected)?.let { DomainResult.Success(it) }
            ?: sharedRefresh(session, rejected).await()
    }

    private suspend fun sharedRefresh(session: BoundSession, rejected: String?): Deferred<DomainResult<String>> =
        refreshMutex.withLock {
            val latest = storage.matching(session)
            val token = latest?.tokens?.usableToken(rejected)
            when {
                latest == null -> CompletableDeferred(unauthenticated())
                token != null -> CompletableDeferred(DomainResult.Success(token))
                else -> {
                    val existing = flight?.takeIf { it.identity === latest.identity && it.result.isActive }
                    val selected = existing ?: RefreshFlight(
                        latest.identity, refreshScope.async { rotate(latest) },
                    ).also { flight = it }
                    selected.result
                }
            }
        }

    private class RefreshFlight(val identity: Any, val result: Deferred<DomainResult<String>>)

    private suspend fun rotate(latest: BoundSession): DomainResult<String> {
        val result = remote.execute({ api.get().refresh(RefreshGrant(latest.tokens.refresh)) }) {
            toSession(it).also { tokens -> require(tokens.id == latest.tokens.id) }
        }
        return storage.commitRefresh(latest, result)
    }
}

private fun StoredSession.usableToken(rejected: String?): String? =
    access.takeIf { usable() && it != rejected }

private fun DomainResult<*>.isTransportFailure(): Boolean =
    this is DomainResult.Failure && (error == DomainError.Network || error == DomainError.Timeout)

internal fun toSession(tokens: AuthTokens): StoredSession {
    val now = nowSeconds()
    require(tokens.access.isNotBlank() && tokens.refresh.isNotBlank() && tokens.expiresIn in 1..Long.MAX_VALUE - now)
    return StoredSession(
        tokens.user.id.toUuid(), tokens.access, tokens.refresh, now + tokens.expiresIn,
    )
}

internal fun OwnProfileDto.toProfile(id: UUID): UserProfile {
    require(this.id.equals(id.toString(), ignoreCase = true) && username.isNotBlank())
    return UserProfile(id, username, hasAvatar = avatarPath != null)
}

private fun unauthenticated() = DomainResult.Failure(DomainError.Unauthenticated)

private fun SessionFailure.toSessionState(): AccountSession = when (this) {
    SessionFailure.MISSING -> AccountSession.Guest
    SessionFailure.EXPIRED -> AccountSession.Expired
    SessionFailure.REVOKED -> AccountSession.Revoked
}

internal interface SessionStorage {
    fun read(): StoredSession?
    fun write(session: StoredSession?)
}

class EncryptedSessionStore @Inject constructor(
    @ApplicationContext context: Context,
    private val config: NetworkConfig,
) : SessionStorage {
    private val file = AtomicFile(File(context.noBackupFilesDir, "soundscape-session"))

    override fun read(): StoredSession? = runCatching {
        val bytes = file.readFully()
        require(bytes.size > IV_BYTES)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, bytes.copyOfRange(0, IV_BYTES)))
        DataInputStream(ByteArrayInputStream(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES))).use {
            require(it.readUTF() == config.url.trimEnd('/'))
            StoredSession(UUID.fromString(it.readUTF()), it.readUTF(), it.readUTF(), it.readLong())
        }
    }.getOrNull()

    override fun write(session: StoredSession?) {
        if (session == null) {
            file.delete()
            return
        }
        val output = ByteArrayOutputStream()
        DataOutputStream(output).use {
            it.writeUTF(config.url.trimEnd('/'))
            it.writeUTF(session.id.toString())
            it.writeUTF(session.access)
            it.writeUTF(session.refresh)
            it.writeLong(session.expiresAt)
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val stream = file.startWrite()
        try {
            stream.write(cipher.iv)
            stream.write(cipher.doFinal(output.toByteArray()))
            file.finishWrite(stream)
        } catch (error: java.io.IOException) {
            file.failWrite(stream)
            throw error
        } catch (error: java.security.GeneralSecurityException) {
            file.failWrite(stream)
            throw error
        }
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(KEY_STORE).apply { load(null) }
        return store.getKey(KEY_ALIAS, null) as? SecretKey
            ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEY_STORE).run {
                init(
                    KeyGenParameterSpec.Builder(
                        KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                    )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .build(),
                )
                generateKey()
            }
    }
}
