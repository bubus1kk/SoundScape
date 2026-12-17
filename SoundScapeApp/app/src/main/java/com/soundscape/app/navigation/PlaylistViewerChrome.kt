package com.soundscape.app.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTopBarShape
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTypography
import com.soundscape.app.playback.HomePlaybackBar
import com.soundscape.app.playback.PlaybackViewModel
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.home.HomeLayout
import com.soundscape.app.presentation.playlist.PlaylistIconButton
import java.net.URI

@Composable
internal fun PlaylistExternalDialog(player: PlaylistViewerPlayback, allowed: () -> Boolean) {
    val handler = LocalUriHandler.current
    var link by remember { mutableStateOf<URI?>(null) }
    val access by rememberUpdatedState(allowed)
    LaunchedEffect(player) {
        player.externalRequests.collect {
            if (access()) {
                if (it.confirm) link = it.uri else runCatching { handler.openUri(it.uri.toString()) }
            }
        }
    }
    if (link != null && allowed()) {
        AlertDialog(onDismissRequest = { link = null },
            title = { Text(stringResource(R.string.playlist_viewer_open_external)) },
            confirmButton = {
                TextButton(onClick = {
                    val uri = link
                    link = null
                    if (uri != null && allowed()) runCatching { handler.openUri(uri.toString()) }
                }) { Text(stringResource(R.string.playlist_viewer_open_external)) }
            },
            dismissButton = {
                TextButton(onClick = { link = null }) { Text(stringResource(R.string.playlist_viewer_back)) }
            })
    }
}

@Composable
private fun PlaylistWideHeader(title: String, search: () -> Unit, profile: () -> Unit) {
    val colors = SoundScapeTheme.colors
    Surface(shape = SoundScapeTopBarShape, color = colors.surface) {
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(start = 14.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), color = colors.text, style = SoundScapeTypography.labelLarge)
            PlaylistIconButton(R.drawable.ic_search, stringResource(R.string.search_title), search,
                tint = colors.text, size = 20.dp)
            PlaylistIconButton(R.drawable.ic_user, stringResource(R.string.map_open_profile), profile,
                tint = colors.text, size = 20.dp)
        }
    }
}

@Composable
internal fun PlaylistChrome(
    controller: NavHostController,
    layout: HomeLayout,
    origin: AppDestination,
    playback: PlaybackViewModel?,
    signIn: () -> Unit,
    navigate: (AppDestination) -> Unit,
    playbackError: suspend () -> Unit,
    content: @Composable () -> Unit,
) {
    val portrait = layout == HomeLayout.Portrait
    Row((if (portrait) Modifier else Modifier.navigationBarsPadding()).fillMaxSize()) {
        if (!portrait) HomeNavigationRail(layout, origin, navigate)
        Column(Modifier.weight(1f)) {
            if (!portrait) PlaylistWideHeader(
                title = if (layout == HomeLayout.Landscape) stringResource(R.string.playlist_viewer_title) else "",
                search = { controller.openNested("search/${origin.route}") },
                profile = { controller.openProfileRoute(ProfileNavigation.Own) },
            )
            Box(Modifier.weight(1f)) { content() }
            if (playback != null) HomePlaybackBar(playback, layout, signIn, playbackError)
            if (portrait) AppBottomBar(origin.route, navigate = navigate)
        }
    }
}
