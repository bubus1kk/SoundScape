package com.soundscape.app.playback

import android.content.ComponentName
import android.content.Context
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

@Singleton
internal class PlaybackConnection @Inject constructor(@param:ApplicationContext private val context: Context) {
    private var future: ListenableFuture<MediaController>? = null

    suspend fun connect(): Boolean {
        val pending = future ?: runCatching { open() }.getOrNull()?.also { future = it } ?: return false
        return suspendCancellableCoroutine { continuation ->
            pending.addListener({
                val connected = runCatching { pending.get().isConnected }.getOrDefault(false)
                if (!connected && future === pending) disconnect()
                continuation.resume(connected)
            }, context.mainExecutorCompat())
        }
    }

    private fun open() = MediaController.Builder(context, SessionToken(context, ComponentName(context,
        PlaybackService::class.java))).setListener(object : MediaController.Listener {
        override fun onDisconnected(controller: MediaController) {
            if (future?.let { it.isDone && runCatching { it.get() === controller }.getOrDefault(false) } == true) {
                disconnect()
            }
        }
    }).buildAsync()

    fun disconnect() {
        val previous = future
        future = null
        previous?.let(MediaController::releaseFuture)
    }

    private fun Context.mainExecutorCompat() = androidx.core.content.ContextCompat.getMainExecutor(this)
}
