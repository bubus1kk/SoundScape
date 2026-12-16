package com.soundscape.app.navigation

import android.app.DownloadManager
import android.content.Intent
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import com.soundscape.app.R
import com.soundscape.app.core.domain.model.AudioCacheLimit
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.repository.PlaybackController
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.network.ConnectivityChecker
import com.soundscape.app.playback.PlaybackAudioCache
import dagger.hilt.android.lifecycle.HiltViewModel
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import android.widget.Toast

private const val REFRESH_MS = 1_000L

internal enum class AudioStorageAction { Idle, SavingLimit, Clearing, PendingClear, Cleared, ClearFailed, LimitFailed }

internal data class AudioStorageReading(
    val bytes: Long? = null, val failed: Boolean = false, val tracks: Int = 0,
)

/** User controls for the single playback cache and explicit Downloads export. */
@HiltViewModel
@OptIn(UnstableApi::class)
internal class AudioStorageViewModel @Inject constructor(
    private val cache: PlaybackAudioCache,
    private val player: PlaybackController,
    private val profile: ProfileSession,
    connectivity: ConnectivityChecker,
) : ViewModel() {
    val limits: StateFlow<AudioCacheLimit?> =
        cache.limits.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)
    val reading = MutableStateFlow(AudioStorageReading())
    val action = MutableStateFlow(AudioStorageAction.Idle)
    val offline = connectivity.observeOffline()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), connectivity.isOffline())
    val playback = player.state
    val currentCache = combine(
        playback.map { it.queue.current?.trackId }.distinctUntilChanged(), reading, profile.accountId,
    ) { id, stats, _ ->
        if (stats.bytes == null || id == null) null else readStorage { cache.read(id) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)
    private var storageOperation: Job? = null

    init {
        viewModelScope.launch {
            reading.subscriptionCount.map { it > 0 }.distinctUntilChanged().collectLatest { subscribed ->
                while (subscribed) {
                    if (storageOperation?.isActive != true) refreshReading()
                    delay(REFRESH_MS)
                }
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
                pending == AudioStorageAction.Clearing -> AudioStorageAction.PendingClear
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
        val tracks = if (bytes != null) readStorage { cache.completeCount() } else null
        reading.value = AudioStorageReading(bytes ?: reading.value.bytes, failed = tracks == null, tracks = tracks ?: 0)
        if (action.value == AudioStorageAction.PendingClear && bytes == 0L) action.value = AudioStorageAction.Cleared
        if (action.value == AudioStorageAction.Cleared && (bytes ?: 0) > 0) action.value = AudioStorageAction.Idle
        return bytes
    }

    private suspend fun <T> readStorage(read: suspend () -> T): T? = try {
        read()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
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
    val context = LocalContext.current

    AudioStorageScreen(
        AudioStorageContent(limit, reading, action, offline, currentCache?.complete == false),
        AudioStorageActions(
            back, model::setLimit, model::clear, model::refresh,
            {
                runCatching { context.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)) }
                    .onFailure { Toast.makeText(context, R.string.offline_folder_failed, Toast.LENGTH_LONG).show() }
            },
        ),
    ) {
        AudioDownloadControl(state.queue.current?.trackId, storage = true) { start ->
            StorageButton(R.string.offline_download_current, start)
        }
    }
}
