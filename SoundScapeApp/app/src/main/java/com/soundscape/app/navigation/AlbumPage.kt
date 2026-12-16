package com.soundscape.app.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.soundscape.app.presentation.media.artistLinks
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.soundscape.app.R
import com.soundscape.app.core.designsystem.ui.theme.SoundScapePalettes
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTypography
import com.soundscape.app.presentation.media.TrackThumbnail
import java.util.UUID
import com.soundscape.app.presentation.R as Art

internal data class AlbumUi(
    val id: UUID,
    val title: String,
    val artist: String? = null,
    val releaseMetadata: String? = null,
    val tracks: List<AlbumTrack> = emptyList(),
)

internal data class AlbumTrack(val title: String, val artist: String?, val duration: String?, val id: UUID? = null)

internal enum class AlbumAvailability { Ready, Loading, Error, Offline, CatalogUnavailable }

private val atlasAlbumPanel = Color(0xFFDCE6F5)

@Composable
internal fun AlbumPage(
    album: AlbumUi?,
    availability: AlbumAvailability,
    back: () -> Unit,
    retry: (() -> Unit)? = null,
    chrome: @Composable () -> Unit = {},
) {
    val colors = SoundScapeTheme.colors
    Column(Modifier.fillMaxSize().background(colors.background), horizontalAlignment = Alignment.CenterHorizontally) {
        AlbumHeader(back)
        if (album == null) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                AlbumUnavailable(availability, retry)
            }
        } else {
            key(album.id) { AlbumContent(album, availability, retry, Modifier.weight(1f)) }
        }
        chrome()
    }
}

@Composable
private fun AlbumHeader(back: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically) {
        AlbumIcon(Art.drawable.ic_ss03_chevron_left, R.string.album_back, action = back)
        Text(stringResource(R.string.album_title), Modifier.weight(1f), color = SoundScapeTheme.colors.text,
            style = SoundScapeTypography.labelLarge, textAlign = TextAlign.Center)
        AlbumIcon(Art.drawable.ic_ellipsis, R.string.album_actions)
    }
}

@Composable
private fun AlbumContent(album: AlbumUi, state: AlbumAvailability, retry: (() -> Unit)?, modifier: Modifier) {
    val colors = SoundScapeTheme.colors
    val panel = if (colors == SoundScapePalettes.AtlasLight) atlasAlbumPanel else colors.surfaceAlt
    val listState = rememberLazyListState()
    LazyColumn(modifier.widthIn(max = 720.dp).fillMaxWidth().drawBehind {
        val metadata = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == 0 }
        val top = if (metadata == null) 0f else metadata.offset + metadata.size + 20.dp.toPx()
        if (listState.layoutInfo.totalItemsCount > 0 && top < size.height) {
            drawRect(panel, topLeft = Offset(0f, top), size = Size(size.width, size.height - top))
        }
    }, state = listState) {
        item { AlbumMetadata(album) }
        item {
            Column(Modifier.fillMaxWidth().background(panel, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .padding(horizontal = 16.dp).padding(top = 18.dp, bottom = 23.dp)) {
                AlbumToolbar()
                if (state != AlbumAvailability.Ready) AlbumStatus(state, retry)
                Text(stringResource(R.string.album_tracks), Modifier.padding(top = 38.dp),
                    color = colors.text, style = SoundScapeTypography.titleLarge)
            }
        }
        if (album.tracks.isEmpty()) {
            item {
                Box(Modifier.fillMaxWidth().background(panel).padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                    EmptyAlbumTracks()
                }
            }
        } else {
            itemsIndexed(album.tracks, key = { index, _ -> index }) { index, track ->
                Box(Modifier.fillMaxWidth().background(panel).padding(horizontal = 16.dp)) {
                    AlbumTrackRow(index + 1, track)
                }
            }
        }
    }
}

@Composable
private fun AlbumMetadata(album: AlbumUi) {
    val colors = SoundScapeTheme.colors
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 19.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(224.dp).background(colors.playerTrack, RoundedCornerShape(14.dp)))
        Text(album.title, Modifier.padding(top = 18.dp), color = colors.text,
            style = SoundScapeTypography.headlineMedium, textAlign = TextAlign.Center)
        album.artist?.let { artist ->
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(artist, color = colors.text, style = SoundScapeTypography.labelLarge)
                Icon(painterResource(Art.drawable.ic_chevron_right), null, Modifier.size(16.dp), colors.textMuted)
            }
        }
        album.releaseMetadata?.let { Text(it, Modifier.padding(top = 8.dp), color = colors.textMuted,
            style = SoundScapeTypography.bodySmall, textAlign = TextAlign.Center) }
    }
}

@Composable
private fun AlbumToolbar() {
    val colors = SoundScapeTheme.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.background(colors.surface, CircleShape).border(1.dp, colors.outline, CircleShape)
            .padding(horizontal = 6.dp)) {
            AlbumIcon(Art.drawable.ic_ss02_share_2, R.string.album_share)
            AlbumIcon(Art.drawable.ic_ss03_bookmark_plus, R.string.album_save)
            AlbumIcon(Art.drawable.ic_ellipsis, R.string.album_actions)
        }
        Row {
            AlbumIcon(Art.drawable.ic_ss03_shuffle, R.string.album_shuffle)
            AlbumIcon(Art.drawable.ic_ss03_play_filled, R.string.album_play, circular = true)
        }
    }
}

@Composable
private fun AlbumTrackRow(number: Int, track: AlbumTrack) {
    val colors = SoundScapeTheme.colors
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(number.toString(), Modifier.widthIn(min = 36.dp), color = colors.textMuted,
            style = SoundScapeTypography.bodySmall, textAlign = TextAlign.Center)
        if (track.id != null) TrackThumbnail(track.id)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(track.title, color = colors.text, style = SoundScapeTypography.labelLarge)
            track.artist?.let { Text(artistLinks(track.id, it), color = colors.textMuted,
                style = SoundScapeTypography.bodySmall) }
        }
        track.duration?.let { Text(it, color = colors.textMuted, style = SoundScapeTypography.bodySmall) }
        AlbumIcon(Art.drawable.ic_ss02_ellipsis_vertical, R.string.album_track_actions)
    }
}

@Composable
private fun AlbumIcon(icon: Int, label: Int, circular: Boolean = false, action: (() -> Unit)? = null) {
    val colors = SoundScapeTheme.colors
    Box(Modifier.size(48.dp).then(if (circular) Modifier.background(colors.outline, CircleShape) else Modifier)
        .clickable(enabled = action != null, role = Role.Button) { action?.invoke() },
        contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), stringResource(label), Modifier.size(if (circular) 16.dp else 22.dp),
            tint = when {
                circular -> colors.surface
                action != null -> colors.text
                else -> colors.outline
            })
    }
}
