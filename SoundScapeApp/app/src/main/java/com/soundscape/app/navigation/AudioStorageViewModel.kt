package com.soundscape.app.navigation

import android.Manifest
import android.app.DownloadManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import com.soundscape.app.R
import com.soundscape.app.core.domain.model.AudioCacheLimit
import com.soundscape.app.core.domain.model.AuthorizedDownload
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.core.domain.repository.PlaybackController
import com.soundscape.app.core.domain.repository.PlaybackSourceResolver
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.network.ConnectivityChecker
import com.soundscape.app.playback.DownloadProgress
import com.soundscape.app.playback.MediaStoreAudioDownloads
import com.soundscape.app.playback.PlaybackAudioCache
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal data class AudioExportTarget(val track: UUID, val session: UUID?)

internal enum class AudioStorageAction { Idle, SavingLimit, Clearing, Cleared, ClearFailed, LimitFailed }

internal data class AudioStorageReading(val bytes: Long? = null, val failed: Boolean = false)

/** User controls for the single playback cache and explicit Downloads export. */
@HiltViewModel
@OptIn(UnstableApi::class)
internal class AudioStorageViewModel @Inject constructor(
    private val cache: PlaybackAudioCache,
    private val downloads: MediaStoreAudioDownloads,
    private val resolver: PlaybackSourceResolver,
    private val player: PlaybackController,
    private val profile: ProfileSession,
    private val clock: Clock,
    connectivity: ConnectivityChecker,
) : ViewModel() {
    val limits: StateFlow<AudioCacheLimit?> =
        cache.limits.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)
    val reading = MutableStateFlow(AudioStorageReading())
    val action = MutableStateFlow(AudioStorageAction.Idle)
    val offline = connectivity.observeOffline()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), connectivity.isOffline())
    val progress = MutableStateFlow<DownloadProgress>(DownloadProgress.Idle)
    val playback = player.state
    val currentCache = combine(
        playback.map { it.queue.current?.trackId }.distinctUntilChanged(), reading, profile.accountId,
    ) { id, stats, _ ->
        if (stats.bytes == null || id == null) null else readStorage { cache.read(id) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)
    private var download: Job? = null
    private var storageOperation: Job? = null

    init {
        refresh()
        viewModelScope.launch {
            profile.signInIdentity.collect {
                cancelDownload()
                progress.value = DownloadProgress.Idle
            }
        }
        viewModelScope.launch {
            downloads.progress.collect {
                if (download?.isActive == true) progress.value = it
            }
        }
    }

    fun setLimit(limit: AudioCacheLimit) = change(AudioStorageAction.SavingLimit) { cache.setLimit(limit) }
    fun clear() = change(AudioStorageAction.Clearing) { cache.clear() }

    private fun change(pending: AudioStorageAction, block: suspend () -> DomainResult<Unit>) {
        if (storageOperation?.isActive == true) return
        storageOperation = viewModelScope.launch {
            action.value = pending
            val result = block()
            val bytes = refreshReading()
            action.value = when {
                pending == AudioStorageAction.Clearing && result is DomainResult.Failure ->
                    AudioStorageAction.ClearFailed
                pending == AudioStorageAction.Clearing && bytes == 0L -> AudioStorageAction.Cleared
                result is DomainResult.Failure -> AudioStorageAction.LimitFailed
                else -> AudioStorageAction.Idle
            }
        }
    }

    fun refresh() {
        if (storageOperation?.isActive == true) return
        storageOperation = viewModelScope.launch { refreshReading() }
    }

    private suspend fun refreshReading(): Long? {
        val bytes = readStorage { cache.bytes() }
        reading.value = AudioStorageReading(bytes ?: reading.value.bytes, failed = bytes == null)
        return bytes
    }

    private suspend fun <T> readStorage(read: suspend () -> T): T? = try {
        read()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    fun exportTarget(): AudioExportTarget? = player.state.value.queue.current?.trackId?.let {
        AudioExportTarget(it, profile.signInIdentity.value)
    }

    fun permissionDenied() { progress.value = DownloadProgress.Unavailable }

    fun download(target: AudioExportTarget) {
        if (download?.isActive == true) return
        if (target != exportTarget()) return
        download = viewModelScope.launch {
            val source = (resolver.resolve(target.track) as? DomainResult.Success)?.value as? PlaybackSource.InApp
            if (source == null || profile.signInIdentity.value != target.session) {
                progress.value = DownloadProgress.Unavailable
                return@launch
            }
            when (val grant = AuthorizedDownload.from(source, clock.instant())) {
                is DomainResult.Failure -> progress.value = DownloadProgress.Unavailable
                is DomainResult.Success -> {
                    if (downloads.download(grant.value) is DomainResult.Failure) {
                        progress.value = DownloadProgress.Unavailable
                    } else progress.value = downloads.progress.value
                }
            }
        }
    }

    fun cancelDownload() {
        download?.cancel()
        if (progress.value is DownloadProgress.Copying) progress.value = DownloadProgress.Cancelled
    }
}

@Composable
internal fun AudioStorageRoute(back: () -> Unit) {
    val model: AudioStorageViewModel = hiltViewModel()
    val limit by model.limits.collectAsStateWithLifecycle()
    val reading by model.reading.collectAsStateWithLifecycle()
    val currentCache by model.currentCache.collectAsStateWithLifecycle()
    val offline by model.offline.collectAsStateWithLifecycle()
    val action by model.action.collectAsStateWithLifecycle()
    val state by model.playback.collectAsStateWithLifecycle()
    val progress by model.progress.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val exportAudio = rememberAudioExportAction(model)

    AudioStorageScreen(
        AudioStorageContent(limit, reading, action, offline, currentCache?.complete == false),
        AudioStorageActions(
            back, model::setLimit, model::clear, model::refresh,
            { runCatching { context.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)) } },
        ),
    ) {
        if (state.queue.current != null) {
            StorageButton(R.string.offline_download_current, exportAudio)
        }
        DownloadFeedback(progress, model::cancelDownload) { uri ->
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri)
                    .setDataAndType(uri, "audio/mpeg").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            }
        }
    }
}
@Composable
private fun rememberAudioExportAction(model: AudioStorageViewModel): () -> Unit {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<AudioExportTarget?>(null) }
    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        val target = pending
        pending = null
        if (target != null) {
            if (allowed) model.download(target) else model.permissionDenied()
        }
    }
    return {
        model.exportTarget()?.let { target ->
            val permission = Manifest.permission.WRITE_EXTERNAL_STORAGE
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED
            ) {
                pending = target
                storagePermission.launch(permission)
            } else model.download(target)
        }
    }
}

@Composable
private fun DownloadFeedback(
    progress: DownloadProgress, cancel: () -> Unit, open: (android.net.Uri) -> Unit,
) {
    when (progress) {
        DownloadProgress.Idle -> Unit
        is DownloadProgress.Copying -> {
            val bytes = progress.bytes.toString()
            val total = progress.total
            Text(if (total == null) stringResource(R.string.offline_download_progress, bytes)
            else stringResource(R.string.offline_download_progress_total, bytes, total.toString()))
            TextButton(onClick = cancel) { Text(stringResource(R.string.offline_download_cancel)) }
        }
        is DownloadProgress.Complete -> TextButton(onClick = { open(progress.uri) }) {
            Text(stringResource(R.string.offline_download_open))
        }
        DownloadProgress.Unavailable -> Text(stringResource(R.string.offline_download_unavailable))
        DownloadProgress.Cancelled -> Text(stringResource(R.string.offline_download_cancelled))
    }
}
