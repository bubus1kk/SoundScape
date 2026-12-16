package com.soundscape.app.presentation.home

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.soundscape.app.presentation.media.artistLinks
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.media.TrackArtwork
import java.util.UUID

private const val RECENT_PLACEHOLDER_COUNT = 6

@Composable
internal fun HomeRecent(
    result: DomainResult<List<HomeRecording>>?,
    layout: HomeLayout,
    play: (HomeRecording) -> Unit,
) {
    val wide = layout != HomeLayout.Portrait
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (wide) {
            val count = (result as? DomainResult.Success)?.value?.size
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                HomeSectionTitle(R.string.home_recent, layout)
                if (layout == HomeLayout.Tablet && count != null && count > 0) {
                    HomeSectionCaption(pluralStringResource(R.plurals.home_recent_count, count, count))
                }
            }
        }
        when (result) {
            null -> RecordingGrid(List(RECENT_PLACEHOLDER_COUNT) { null }, layout, play)
            is DomainResult.Failure -> HomeMusicNotice(R.string.home_recent_failed, R.drawable.ic_alert)
            is DomainResult.Success -> {
                if (result.value.isEmpty()) HomeMusicNotice(
                    R.string.home_recent_empty, R.drawable.ic_headphones, R.string.home_recent_empty_description,
                ) else RecordingGrid(result.value, layout, play)
            }
        }
    }
}

@Composable
private fun RecordingGrid(items: List<HomeRecording?>, layout: HomeLayout, play: (HomeRecording) -> Unit) {
    val columns = homeHistoryColumns(layout, LocalDensity.current.fontScale)
    items.chunked(columns).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(if (layout == HomeLayout.Tablet) 16.dp else 8.dp)) {
            repeat(columns) { index ->
                Box(Modifier.weight(1f, fill = true)) {
                    if (index < row.size) RecordingTile(row[index], layout, play)
                }
            }
        }
    }
}

@Composable
private fun RecordingTile(recording: HomeRecording?, layout: HomeLayout, play: (HomeRecording) -> Unit) {
    val colors = SoundScapeTheme.colors
    val wide = layout != HomeLayout.Portrait
    val track = recording?.track
    val action = if (recording == null) Modifier else Modifier.clickable(
        role = Role.Button,
        onClickLabel = stringResource(
            if (track?.availability == TrackAvailability.EXTERNAL_ONLY) R.string.home_open_external
            else R.string.home_play_recording,
        ),
    ) { play(recording) }
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(if (wide) 12.dp else 8.dp),
        color = if (wide) colors.surface else colors.surfaceAlt, contentColor = colors.text) {
        if (wide) {
            RecordingWideContent(recording, layout, action)
        } else {
            Row(action.heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                RecordingArt(recording?.id, Modifier.size(56.dp), recording == null, 20.dp)
                if (recording == null) {
                    RecordingLines(Modifier.weight(1f).padding(start = 8.dp, end = 6.dp))
                } else {
                    RecordingTitle(recording, Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun RecordingWideContent(recording: HomeRecording?, layout: HomeLayout, action: Modifier) {
    val tablet = layout == HomeLayout.Tablet
    Column(
        action.heightIn(min = if (tablet) 164.dp else 119.dp).padding(if (tablet) 14.dp else 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        RecordingArt(
            recording?.id,
            Modifier.fillMaxWidth().height(if (tablet) 92.dp else 66.dp).clip(RoundedCornerShape(8.dp)),
            recording == null,
            if (tablet) 24.dp else 18.dp,
        )
        if (recording == null) {
            RecordingLines(Modifier.padding(top = 5.dp))
        } else {
            RecordingTitle(recording, Modifier.fillMaxWidth(), wide = true)
            recording.artist?.let {
                Text(
                    artistLinks(recording.id, it, recording.credits), color = SoundScapeTheme.colors.textMuted,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 16.sp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun RecordingTitle(recording: HomeRecording, modifier: Modifier, wide: Boolean = false) {
    val label = MaterialTheme.typography.labelMedium
    val maxLines = when {
        isLargeHomeText(LocalDensity.current.fontScale) -> Int.MAX_VALUE
        wide -> 1
        else -> 2
    }
    Text(
        recording.title ?: stringResource(R.string.home_recording_unknown), modifier,
        style = if (wide) label.copy(fontSize = 13.sp, lineHeight = 18.sp) else label,
        maxLines = maxLines, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun RecordingLines(modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        HomeSkeleton(Modifier.widthIn(max = 85.dp).fillMaxWidth().height(9.dp), homeLoadingTitle, 3.dp)
        HomeSkeleton(Modifier.widthIn(max = 61.dp).fillMaxWidth().height(7.dp), homeLoadingCaption, 3.dp)
    }
}

@Composable
private fun RecordingArt(trackId: UUID?, modifier: Modifier, loading: Boolean, iconSize: Dp) {
    val colors = SoundScapeTheme.colors
    if (loading) {
        HomeSkeleton(modifier, homeLoadingHistoryArt, radius = 0.dp)
    } else {
        Surface(modifier, color = colors.primarySoft) {
            Box(contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_music), null, Modifier.size(iconSize), tint = colors.primary)
                TrackArtwork(trackId, Modifier.matchParentSize(), RoundedCornerShape(0.dp))
            }
        }
    }
}
