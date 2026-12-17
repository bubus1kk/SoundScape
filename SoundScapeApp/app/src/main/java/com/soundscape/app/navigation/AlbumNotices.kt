package com.soundscape.app.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.soundscape.app.R
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTypography
import com.soundscape.app.presentation.R as Art

private const val ALBUM_TITLE_SKELETON_WIDTH = 0.5f
private const val ALBUM_ARTIST_SKELETON_WIDTH = 0.32f

@Composable
internal fun EmptyAlbumTracks() {
    val colors = SoundScapeTheme.colors
    Column(
        Modifier.fillMaxWidth().heightIn(min = 125.dp).background(colors.surface, RoundedCornerShape(14.dp))
            .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(painterResource(Art.drawable.ic_music), null, Modifier.size(24.dp), colors.primary)
        Text(stringResource(R.string.album_empty), color = colors.text, style = SoundScapeTypography.titleMedium,
            textAlign = TextAlign.Center)
        Box(Modifier.heightIn(min = 42.dp).widthIn(max = 280.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.album_empty_detail), color = colors.textMuted,
                style = SoundScapeTypography.bodySmall, textAlign = TextAlign.Center)
        }
    }
}

@Composable
internal fun AlbumMessage(icon: Int, title: Int, detail: Int, retry: (() -> Unit)? = null) {
    val colors = SoundScapeTheme.colors
    Column(Modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(14.dp)).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(painterResource(icon), null, Modifier.size(24.dp), colors.primary)
        Text(stringResource(title), color = colors.text, style = SoundScapeTypography.titleMedium,
            textAlign = TextAlign.Center)
        Text(stringResource(detail), color = colors.textMuted, style = SoundScapeTypography.bodySmall,
            textAlign = TextAlign.Center)
        if (retry != null) TextButton(onClick = retry) { Text(stringResource(R.string.album_retry)) }
    }
}

@Composable
internal fun AlbumUnavailable(state: AlbumAvailability, retry: (() -> Unit)?) {
    Column(Modifier.widthIn(max = 440.dp).fillMaxWidth().padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        when (state) {
            AlbumAvailability.Loading -> AlbumLoading()
            AlbumAvailability.Error -> AlbumMessage(
                Art.drawable.ic_alert, R.string.album_error, R.string.album_error_detail, retry,
            )
            AlbumAvailability.Offline -> AlbumMessage(
                Art.drawable.ic_offline, R.string.album_offline, R.string.album_offline_detail, retry,
            )
            AlbumAvailability.Ready, AlbumAvailability.CatalogUnavailable -> AlbumMessage(
                Art.drawable.ic_ss05_disc_3, R.string.album_unavailable, R.string.album_unavailable_detail,
            )
        }
    }
}

@Composable
internal fun AlbumStatus(state: AlbumAvailability, retry: (() -> Unit)?) {
    val colors = SoundScapeTheme.colors
    val label = when (state) {
        AlbumAvailability.Loading -> R.string.album_refreshing
        AlbumAvailability.Error -> R.string.album_refresh_failed
        AlbumAvailability.Offline -> R.string.album_cached
        AlbumAvailability.CatalogUnavailable -> R.string.album_unavailable
        AlbumAvailability.Ready -> return
    }
    Row(Modifier.fillMaxWidth().padding(top = 12.dp).background(colors.surface, RoundedCornerShape(10.dp))
        .padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f), color = colors.text, style = SoundScapeTypography.bodySmall)
        if (state == AlbumAvailability.Error && retry != null) {
            TextButton(onClick = retry) { Text(stringResource(R.string.album_retry)) }
        }
    }
}

@Composable
private fun AlbumLoading() {
    val colors = SoundScapeTheme.colors
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(224.dp).background(colors.playerTrack, RoundedCornerShape(14.dp)))
        Box(Modifier.fillMaxWidth(ALBUM_TITLE_SKELETON_WIDTH).height(24.dp)
            .background(colors.playerTrack, RoundedCornerShape(8.dp)))
        Box(Modifier.fillMaxWidth(ALBUM_ARTIST_SKELETON_WIDTH).height(16.dp)
            .background(colors.playerTrack, RoundedCornerShape(6.dp)))
        Text(stringResource(R.string.album_loading), color = colors.textMuted, style = SoundScapeTypography.bodySmall)
    }
}
