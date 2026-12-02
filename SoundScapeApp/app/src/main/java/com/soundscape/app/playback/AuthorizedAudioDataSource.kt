package com.soundscape.app.playback

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener

/** Routes one load to cache, cache-only or the ordinary Media3 upstream. */
@UnstableApi
internal class AuthorizedAudioDataSource(
    private val upstream: DataSource.Factory,
    private val select: (Uri, String?) -> Pair<DataSource, (() -> Unit)?>,
) : DataSource {
    private val listeners = mutableSetOf<TransferListener>()
    private var current: DataSource? = null
    private var release: (() -> Unit)? = null

    override fun addTransferListener(transferListener: TransferListener) {
        if (listeners.add(transferListener)) current?.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val (source, unpin) = if (dataSpec.key == null && dataSpec.uri.scheme != LOCAL_CACHE_SCHEME) {
            upstream.createDataSource() to null
        } else select(dataSpec.uri, dataSpec.key)
        current = source
        release = unpin
        var opened = false
        try {
            listeners.forEach(source::addTransferListener)
            return source.open(dataSpec).also { opened = true }
        } finally { if (!opened) runCatching { close() } }
    }

    override fun getUri(): Uri? = current?.uri
    override fun getResponseHeaders(): Map<String, List<String>> = current?.responseHeaders.orEmpty()
    override fun read(buffer: ByteArray, offset: Int, length: Int) = checkNotNull(current).read(buffer, offset, length)

    override fun close() {
        try { current?.close() } finally {
            current = null
            val unpin = release
            release = null
            unpin?.invoke()
        }
    }
}
