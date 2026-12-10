package com.soundscape.app.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavHostController
import com.soundscape.app.core.domain.model.MediaShareToken
import java.net.URI
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

internal data class PlaylistLink(val id: UUID, val proof: MediaShareToken)

internal data class PlaylistLinkRequest(val id: UUID, val key: UUID)

private val playlistSharePath = Regex("/(?:functions/v1/v1-open-share/)?share/PLAYLIST/([0-9a-fA-F-]{36})")
private val playlistShareProof = Regex("[a-zA-Z0-9_-]{32,256}")

internal fun parsePlaylistLink(text: String): PlaylistLink? {
    val uri = runCatching { URI(text.trim()) }.getOrNull()?.takeIf(::hasPlaylistLinkOrigin) ?: return null
    val rawId = playlistSharePath.matchEntire(uri.rawPath.orEmpty())?.groupValues?.get(1)
    val id = rawId?.let { runCatching { UUID.fromString(it) }.getOrNull() }
    val token = uri.rawFragment?.takeIf(playlistShareProof::matches)
    return if (id != null && id.toString().equals(rawId, ignoreCase = true) && token != null) {
        PlaylistLink(id, MediaShareToken(token))
    } else null
}

private fun hasPlaylistLinkOrigin(uri: URI): Boolean {
    val clean = uri.rawQuery == null && uri.rawUserInfo == null
    val origin = if (uri.isAbsolute) uri.scheme.equals("https", ignoreCase = true) && uri.host != null
        else uri.rawAuthority == null
    return clean && origin
}

@Composable
internal fun NavigateFromSharedPlaylist(
    controller: NavHostController, request: PlaylistLinkRequest?, consume: () -> Unit,
) {
    LaunchedEffect(request) {
        if (request != null) {
            controller.navigate(playlistViewerRoute(request.id, AppDestination.Music.route, request.key))
            consume()
        }
    }
}

@Singleton
internal class PlaylistLinkStore @Inject constructor() {
    private val pending = mutableMapOf<UUID, PlaylistLink>()

    fun store(link: PlaylistLink): PlaylistLinkRequest {
        val key = UUID.randomUUID()
        pending[key] = link
        return PlaylistLinkRequest(link.id, key)
    }

    fun take(key: UUID): PlaylistLink? = pending.remove(key)
}
