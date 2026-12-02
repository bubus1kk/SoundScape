package com.soundscape.app.offline

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import androidx.work.workDataOf
import com.soundscape.app.core.data.offline.OfflineSyncEngine
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.SyncRequestStatus
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.SyncRequester
import dagger.Binds
import dagger.Module
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val ACCOUNT = "account"
private const val WAKE = "wake"

/** Persists network-constrained work. Mutation data lives entirely in Room. */
internal class OfflineWork @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val profile: ProfileSession,
) : SyncRequester {
    private val work get() = WorkManager.getInstance(context)

    override suspend fun requestSync(): DomainResult<SyncRequestStatus> {
        val account = profile.accountId.value ?: return DomainResult.Failure(DomainError.Unauthenticated)
        return try {
            val outstanding = withContext(Dispatchers.IO) { work.getWorkInfosForUniqueWork(chain(account)).get() }
            if (outstanding.any { !it.state.isFinished }) DomainResult.Success(SyncRequestStatus.ALREADY_PENDING)
            else {
                enqueue(account)
                DomainResult.Success(SyncRequestStatus.ACCEPTED)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            DomainResult.Failure(DomainError.Unexpected)
        }
    }

    /** Appends new work so a commit racing the end of a drain is still delivered. */
    suspend fun enqueue(account: UUID) {
        work.enqueueUniqueWork(chain(account), ExistingWorkPolicy.APPEND_OR_REPLACE, offlineRequest(account)).await()
    }

    /** Cancels all work for the account when the active identity changes. */
    suspend fun cancel(account: UUID) { work.cancelAllWorkByTag(chain(account)).await() }

    /** Arms a single wake-up without delaying independent newly queued objects. */
    suspend fun scheduleWake(account: UUID, delay: Long) {
        val request = offlineRequest(account, delay)
        work.enqueueUniqueWork("offline-wake/$account", ExistingWorkPolicy.REPLACE, request).await()
    }

    private fun chain(account: UUID) = "offline-sync/$account"
}

internal fun offlineRequest(account: UUID, delay: Long? = null) =
    OneTimeWorkRequestBuilder<OfflineSyncWorker>()
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .setInputData(workDataOf(ACCOUNT to account.toString(), WAKE to (delay != null)))
        .setInitialDelay(delay ?: 0, TimeUnit.MILLISECONDS)
        .addTag("offline-sync/$account")
        .build()

/** Entry point for Android's persistent worker factory. */
@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface OfflineWorkerEntryPoint {
    fun offlineSyncEngine(): OfflineSyncEngine
    fun offlineWork(): OfflineWork
}

/** Sequentially drains the selected account or wakes its immediate work chain. */
class OfflineSyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val account = inputData.getString(ACCOUNT)?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            ?: return Result.failure()
        val entry = EntryPointAccessors.fromApplication(applicationContext, OfflineWorkerEntryPoint::class.java)
        val work = entry.offlineWork()
        return if (inputData.getBoolean(WAKE, false)) {
            work.enqueue(account)
            Result.success()
        } else drain(entry.offlineSyncEngine(), work, account)
    }

    private suspend fun drain(engine: OfflineSyncEngine, work: OfflineWork, account: UUID): Result =
        when (val drained = engine.drain(account)) {
            is DomainResult.Failure -> Result.retry()
            is DomainResult.Success -> {
                val next = drained.value
                if (next != null) {
                    val delay = next - System.currentTimeMillis()
                    if (delay > 0) work.scheduleWake(account, delay) else work.enqueue(account)
                }
                Result.success()
            }
        }
}

/** Binds the domain sync action to WorkManager. */
@Module
@InstallIn(SingletonComponent::class)
internal interface OfflineWorkModule {
    @Binds fun requester(implementation: OfflineWork): SyncRequester
}
