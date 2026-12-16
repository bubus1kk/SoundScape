package com.soundscape.app.playback

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.soundscape.app.core.domain.model.AuthorizedDownload
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.core.domain.repository.PlaybackSourceResolver
import com.soundscape.app.core.domain.repository.ProfileSession
import java.time.Clock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class ExportState(val track: UUID? = null, val progress: DownloadProgress = DownloadProgress.Idle) {
    val busy get() = progress is DownloadProgress.Copying || progress == DownloadProgress.Checking
}

/** One foreground transfer shared by track menus and settings, scoped to a single sign-in. */
@Singleton
@OptIn(UnstableApi::class)
internal class AudioExport @Inject constructor(
    private val downloads: MediaStoreAudioDownloads,
    private val resolver: PlaybackSourceResolver,
    private val cache: PlaybackAudioCache,
    private val profile: ProfileSession,
    private val clock: Clock,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var task: Job? = null
    private val mutable = MutableStateFlow(ExportState())
    val state = mutable.asStateFlow()
    val identity = profile.signInIdentity

    init {
        scope.launch {
            identity.collect {
                task?.cancel()
                mutable.value = ExportState()
            }
        }
        scope.launch {
            downloads.progress.collect {
                if (it is DownloadProgress.Copying && mutable.value.busy && task?.isActive == true) {
                    mutable.value = mutable.value.copy(progress = it)
                }
            }
        }
    }

    suspend fun check(track: UUID): DownloadProgress {
        val owner = profile.accountId.value
        val session = identity.value
        val result = resolver.resolve(track)
        if (identity.value == session) cache.reviewResult(track, owner, result)
        val source = (result as? DomainResult.Success)?.value as? PlaybackSource.InApp
        return when {
            result is DomainResult.Failure -> DownloadProgress.Failed
            source?.trackId == track && source.downloadAllowed -> DownloadProgress.Idle
            else -> DownloadProgress.Unavailable
        }
    }

    fun start(track: UUID, session: UUID?, permission: Boolean) {
        if (task?.isCompleted == false || identity.value != session) return
        if (!permission) {
            mutable.value = ExportState(track, DownloadProgress.Denied)
            return
        }
        mutable.value = ExportState(track, DownloadProgress.Checking)
        task = scope.launch {
            val result = try {
                transfer(track, session)
            } catch (cancelled: CancellationException) {
                if (identity.value == session) mutable.value = ExportState(track, DownloadProgress.Cancelled)
                throw cancelled
            } catch (_: Exception) {
                DownloadProgress.Failed
            }
            if (identity.value == session) mutable.value = ExportState(track, result)
        }
    }

    fun cancel() { task?.cancel() }

    private suspend fun transfer(track: UUID, session: UUID?): DownloadProgress {
        val owner = profile.accountId.value
        val result = resolver.resolveDownload(track)
        currentCoroutineContext().ensureActive()
        if (identity.value == session) cache.reviewResult(track, owner, result)
        currentCoroutineContext().ensureActive()
        val source = (result as? DomainResult.Success)?.value as? PlaybackSource.InApp
        val grant = source?.takeIf {
            it.trackId == track && it.downloadUri?.scheme == "https" && it.downloadUri != it.streamUri
        }?.let { AuthorizedDownload.from(it, clock.instant()) as? DomainResult.Success }
        return when {
            identity.value != session -> DownloadProgress.Cancelled
            result is DomainResult.Failure -> DownloadProgress.Failed
            grant == null -> DownloadProgress.Unavailable
            else -> {
                downloads.download(grant.value)
                downloads.progress.value
            }
        }
    }
}
