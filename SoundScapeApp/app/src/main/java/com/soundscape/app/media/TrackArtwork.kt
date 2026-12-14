package com.soundscape.app.media

import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.soundscape.app.core.data.TrackArtworkCatalog
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.network.ConnectivityChecker
import com.soundscape.app.presentation.media.LocalTrackArtwork
import com.soundscape.app.presentation.media.TrackArtworkRenderer
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

private const val MAX_CACHE = 1024
private const val NOT_FOUND_TTL_MS = 120_000L

@HiltViewModel
internal class TrackArtworkViewModel @Inject constructor(
    private val catalog: TrackArtworkCatalog,
    private val connectivity: ConnectivityChecker,
) : ViewModel() {
    val offline = connectivity.observeOffline()
    fun isOffline(): Boolean = connectivity.isOffline()

    private val covers = mutableStateMapOf<UUID, String>()
    private val cached = LinkedHashMap<UUID, Long>()
    private val pending = Channel<UUID>(Channel.UNLIMITED)

    init {
        viewModelScope.launch {
            while (true) {
                load(pending.receiveArtworkBatch().filterNot(::cachedNow))
            }
        }
    }

    fun url(id: UUID): String? = covers[id]

    fun request(id: UUID) {
        if (!cachedNow(id)) pending.trySend(id)
    }

    private fun cachedNow(id: UUID): Boolean = (cached[id] ?: 0L) > SystemClock.elapsedRealtime()

    private suspend fun load(ids: List<UUID>) {
        if (ids.isEmpty()) return
        val result = catalog.urls(ids)
        if (result is DomainResult.Success) {
            for (id in ids) {
                val cover = verifiedArtworkUrl(result.value[id.toString()])
                if (cover != null) covers[id] = cover else covers.remove(id)
                cached.remove(id)
                cached[id] = if (cover != null) Long.MAX_VALUE else SystemClock.elapsedRealtime() + NOT_FOUND_TTL_MS
            }
            while (cached.size > MAX_CACHE) {
                val oldest = cached.keys.first()
                cached.remove(oldest)
                covers.remove(oldest)
            }
        }
    }
}

@Composable
internal fun ProvideTrackArtwork(model: TrackArtworkViewModel, content: @Composable () -> Unit) {
    val offline by model.offline.collectAsStateWithLifecycle(initialValue = model.isOffline())
    val renderer: TrackArtworkRenderer = remember(model, offline) {
        { id, modifier, shape ->
            LaunchedEffect(model, offline, id) { if (!offline) model.request(id) }
            TrackArtworkImage(model.url(id), modifier, shape)
        }
    }
    CompositionLocalProvider(LocalTrackArtwork provides renderer, content = content)
}

@Composable
internal fun TrackArtworkImage(url: String?, modifier: Modifier, shape: Shape) {
    if (url != null) AsyncImage(
        model = url, contentDescription = null,
        imageLoader = trackArtworkLoader(LocalContext.current),
        modifier = modifier.clip(shape), contentScale = ContentScale.Crop,
    )
}

// A separate client: no Supabase token, cookies, or redirect to a different host.
@Volatile private var artworkLoader: ImageLoader? = null

private fun trackArtworkLoader(context: Context): ImageLoader =
    artworkLoader ?: synchronized(TrackArtworkViewModel::class.java) {
        artworkLoader ?: ImageLoader.Builder(context.applicationContext)
            .components {
                add(OkHttpNetworkFetcherFactory(
                    OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build(),
                ))
            }
            .build().also { artworkLoader = it }
    }
