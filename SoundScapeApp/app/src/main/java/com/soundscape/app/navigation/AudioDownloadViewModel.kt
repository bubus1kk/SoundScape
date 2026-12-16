package com.soundscape.app.navigation

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.soundscape.app.R
import com.soundscape.app.core.network.ConnectivityChecker
import com.soundscape.app.playback.AudioExport
import com.soundscape.app.playback.DownloadProgress
import com.soundscape.app.playback.PlaybackCoordinator
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn

@HiltViewModel
internal class AudioDownloadViewModel @Inject constructor(
    val export: AudioExport,
    val player: PlaybackCoordinator,
    connectivity: ConnectivityChecker,
) : ViewModel() {
    val offline = connectivity.observeOffline()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), connectivity.isOffline())
}

/** Reuses the same transfer, permission request and file action in all three entry points. */
@Composable
internal fun AudioDownloadControl(
    track: UUID?, storage: Boolean = false, button: @Composable (() -> Unit) -> Unit,
) {
    val model: AudioDownloadViewModel = hiltViewModel()
    val export = model.export
    val session by export.identity.collectAsStateWithLifecycle()
    val state by export.state.collectAsStateWithLifecycle()
    val offline by model.offline.collectAsStateWithLifecycle()
    val start = rememberExportAction(export, track, session)
    if (!state.busy && !offline && track != null) {
        when (model.player.downloadAllowed(track)) {
            true -> button(start)
            false -> Unit
            null -> CheckDownload(model, track, session) { button(start) }
        }
    }
    if (storage || state.track == track) DownloadFeedback(state.progress, export::cancel)
}

/** Never resolve a second stream merely because the owner opened a track menu. */
@Composable
private fun CheckDownload(
    model: AudioDownloadViewModel, track: UUID, session: UUID?, button: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var progress by androidx.compose.runtime.remember(track, session) { mutableStateOf<DownloadProgress?>(null) }
    if (progress == DownloadProgress.Idle) {
        button()
    } else {
        TextButton(enabled = progress != DownloadProgress.Checking, onClick = {
            progress = DownloadProgress.Checking
            scope.launch { progress = model.export.check(track) }
        }) { Text(stringResource(R.string.offline_download_check)) }
        progress?.let { StorageText(stringResource(checkLabel(it))) }
    }
}

private fun checkLabel(progress: DownloadProgress) = when (progress) {
    DownloadProgress.Checking -> R.string.offline_download_checking
    DownloadProgress.Unavailable -> R.string.offline_download_unavailable
    else -> R.string.offline_download_error
}

@Composable
private fun rememberExportAction(export: AudioExport, track: UUID?, session: UUID?): () -> Unit {
    val context = LocalContext.current
    var pending by rememberSaveable { mutableStateOf<UUID?>(null) }
    var owner by rememberSaveable { mutableStateOf<UUID?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        pending?.let { export.start(it, owner, allowed) }
        pending = null
    }
    return {
        if (track != null) {
            val write = Manifest.permission.WRITE_EXTERNAL_STORAGE
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                ContextCompat.checkSelfPermission(context, write) != PackageManager.PERMISSION_GRANTED
            ) {
                pending = track
                owner = session
                permission.launch(write)
            } else export.start(track, session, true)
        }
    }
}

@Composable
internal fun DownloadFeedback(progress: DownloadProgress, cancel: () -> Unit) {
    when (progress) {
        DownloadProgress.Idle -> Unit
        DownloadProgress.Checking, is DownloadProgress.Copying -> {
            StorageText(downloadLabel(progress))
            TextButton(onClick = cancel) { Text(stringResource(R.string.offline_download_cancel)) }
        }
        is DownloadProgress.Complete -> {
            val context = LocalContext.current
            StorageText(stringResource(R.string.full_player_download_saved))
            TextButton(onClick = {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(progress.uri, "audio/mpeg")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                }.onFailure { Toast.makeText(context, R.string.offline_open_failed, Toast.LENGTH_LONG).show() }
            }) { Text(stringResource(R.string.offline_download_open)) }
        }
        DownloadProgress.Unavailable -> StorageText(stringResource(R.string.offline_download_unavailable))
        DownloadProgress.Cancelled -> StorageText(stringResource(R.string.offline_download_cancelled))
        DownloadProgress.NoSpace -> StorageText(stringResource(R.string.offline_download_space))
        DownloadProgress.Denied -> StorageText(stringResource(R.string.offline_download_denied))
        DownloadProgress.Failed -> StorageText(stringResource(R.string.offline_download_error))
    }
}

@Composable
private fun downloadLabel(progress: DownloadProgress): String {
    if (progress !is DownloadProgress.Copying) return stringResource(R.string.offline_download_checking)
    val bytes = progress.bytes.toString()
    return if (progress.total == null) stringResource(R.string.offline_download_progress, bytes)
    else stringResource(R.string.offline_download_progress_total, bytes, progress.total.toString())
}
