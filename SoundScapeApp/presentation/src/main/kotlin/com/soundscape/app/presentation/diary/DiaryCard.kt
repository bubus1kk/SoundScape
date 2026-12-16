package com.soundscape.app.presentation.diary

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.presentation.R

@Composable
internal fun DiaryCard(
    record: DiaryRecord, track: String?, open: () -> Unit, cover: @Composable (DiaryRecord, Modifier) -> Unit,
) {
    Surface(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
        color = SoundScapeTheme.colors.surface, contentColor = SoundScapeTheme.colors.text, onClick = open) {
        Column {
            if (record.photoCount > 0) {
                Box(Modifier.fillMaxWidth().height(146.dp).background(SoundScapeTheme.colors.primarySoft)) {
                    cover(record, Modifier.matchParentSize())
                    if (record.photoCount > 1) {
                        Surface(
                            Modifier.align(Alignment.BottomEnd).padding(8.dp),
                            color = SoundScapeTheme.colors.primarySoft, shape = MaterialTheme.shapes.small,
                        ) {
                            Text(stringResource(R.string.diary_more_photos, record.photoCount - 1),
                                Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                        }
                    }
                }
            }
            DiaryCardContent(record, track)
        }
    }
}

@Composable
private fun DiaryCardContent(record: DiaryRecord, track: String?) {
    val compact = record.photoCount == 0
    val colors = SoundScapeTheme.colors
    val styles = MaterialTheme.typography
    Box(Modifier.fillMaxWidth().padding(horizontal = 15.dp)) {
        Column(Modifier.fillMaxWidth().padding(top = if (compact) 12.dp else 5.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(record.date?.format(diaryDate).orEmpty(), Modifier.weight(1f),
                    style = styles.bodySmall.copy(fontSize = 11.sp), color = colors.textMuted)
                DiaryVisibility(record.visibility)
            }
            Column(Modifier.padding(top = if (compact) 10.dp else 4.dp, end = if (compact) 24.dp else 0.dp)) {
                Text(record.title.ifBlank { stringResource(R.string.diary_untitled) },
                    style = if (compact) styles.labelLarge else styles.titleMedium,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                record.location?.let {
                    if (compact) Spacer(Modifier.height(8.dp))
                    DiaryCardLine(R.drawable.ic_map_pin, it)
                }
                record.body?.takeIf(String::isNotBlank)?.let {
                    Text(it, Modifier.padding(top = 4.dp), style = styles.bodySmall, maxLines = 4,
                        overflow = TextOverflow.Ellipsis, color = colors.textMuted)
                }
            }
            DiaryCardMusic(record, track, compact)
            record.status.label()?.let {
                Surface(color = colors.primarySoft, shape = MaterialTheme.shapes.small) {
                    Text(stringResource(it), Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        style = styles.labelSmall)
                }
            }
        }
        if (compact) DiaryIcon(R.drawable.ic_chevron_right, modifier = Modifier.align(Alignment.CenterEnd)
            .size(20.dp), tint = colors.textMuted)
    }
}

@Composable
private fun DiaryCardMusic(record: DiaryRecord, track: String?, compact: Boolean) {
    val colors = SoundScapeTheme.colors
    Row(Modifier.padding(top = if (compact) 14.dp else 28.dp).heightIn(min = 20.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            val label = track ?: record.tracks.takeIf { it.isNotEmpty() }?.let {
                pluralStringResource(R.plurals.diary_tracks, it.size, it.size)
            }
            if (label != null) DiaryCardLine(R.drawable.ic_music, label)
        }
        if (!compact) DiaryIcon(R.drawable.ic_chevron_right, tint = colors.textMuted)
    }
}

@Composable
internal fun DiaryVisibility(visibility: Visibility) {
    val muted = SoundScapeTheme.colors.textMuted
    val icon = if (visibility == Visibility.PUBLIC) R.drawable.ic_globe else R.drawable.ic_lock
    DiaryIcon(icon, modifier = Modifier.size(16.dp), tint = muted)
    Text(stringResource(visibility.label()), Modifier.padding(start = 4.dp),
        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp), color = muted)
}

@Composable
private fun DiaryCardLine(icon: Int, text: String) {
    val music = icon == R.drawable.ic_music
    val colors = SoundScapeTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        DiaryIcon(icon, modifier = Modifier.size(16.dp), tint = if (music) colors.primary else colors.textMuted)
        Text(text, Modifier.padding(start = if (music) 8.dp else 4.dp),
            style = if (music) MaterialTheme.typography.labelMedium
                else MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
            color = if (music) colors.text else colors.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun DiaryRefreshNotice(state: DiaryScreenState, retry: () -> Unit) {
    val label = when {
        state.offline -> R.string.diary_offline
        state.failed -> R.string.diary_refresh_error
        state.loading -> R.string.diary_refreshing
        else -> return
    }
    DiaryNotice(label, retry, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
}

@Composable
internal fun DiaryNotice(label: Int, retry: () -> Unit, modifier: Modifier = Modifier) {
    val colors = SoundScapeTheme.colors
    val error = label == R.string.diary_refresh_error || label == R.string.entry_cached
    val icon = when {
        error -> R.drawable.ic_alert
        label == R.string.diary_offline -> R.drawable.ic_offline
        else -> R.drawable.ic_refresh_cw
    }
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
        color = if (error) MaterialTheme.colorScheme.errorContainer else colors.primarySoft) {
        Row(Modifier.padding(horizontal = 14.dp).heightIn(min = 76.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            DiaryIcon(icon, tint = if (error) colors.danger else colors.primary)
            Column(Modifier.weight(1f).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = colors.text)
                if (label == R.string.diary_offline) {
                    Text(stringResource(R.string.diary_cache_hint), style = MaterialTheme.typography.bodySmall,
                        color = colors.textMuted)
                }
            }
            if (error) {
                androidx.compose.material3.TextButton(onClick = retry) { Text(stringResource(R.string.diary_retry)) }
            }
        }
    }
}
