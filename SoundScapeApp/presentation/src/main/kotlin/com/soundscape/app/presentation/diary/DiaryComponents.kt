package com.soundscape.app.presentation.diary

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val russian = Locale.forLanguageTag("ru")
internal val diaryDate = DateTimeFormatter.ofPattern("d MMMM uuuu", russian)
private val monthFormat = DateTimeFormatter.ofPattern("LLLL uuuu", russian)

@Composable
internal fun DiaryControls(
    map: Boolean, changeMode: (Boolean) -> Unit, search: Boolean, openSearch: () -> Unit,
    text: String, edit: (String) -> Unit, period: String?, setPeriod: (String?) -> Unit, months: List<YearMonth>,
) {
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Surface(color = SoundScapeTheme.colors.primarySoft, shape = MaterialTheme.shapes.medium) {
            Row(Modifier.padding(4.dp)) {
                DiaryTab(R.drawable.ic_ss02_list, R.string.diary_timeline, !map, Modifier.weight(1f)) {
                    changeMode(false)
                }
                DiaryTab(R.drawable.ic_map, R.string.diary_map, map, Modifier.weight(1f)) { changeMode(true) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            if (search) {
                Surface(
                    modifier = Modifier.weight(1f), color = SoundScapeTheme.colors.surface,
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 8.dp)) {
                        DiaryIcon(R.drawable.ic_search)
                        BasicTextField(
                            text, edit, Modifier.weight(1f).padding(start = 8.dp),
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = SoundScapeTheme.colors.text),
                            decorationBox = { inner ->
                                Box {
                                    if (text.isEmpty()) Text(stringResource(R.string.diary_search_hint),
                                        style = MaterialTheme.typography.bodySmall)
                                    inner()
                                }
                            },
                        )
                        DiaryIconButton(R.drawable.ic_x, R.string.diary_clear) { edit("") }
                    }
                }
            } else {
                Text(stringResource(R.string.diary_caption), Modifier.weight(1f),
                    color = SoundScapeTheme.colors.textMuted, style = MaterialTheme.typography.bodySmall)
                DiaryIconButton(R.drawable.ic_search, R.string.diary_search, openSearch)
            }
            Box {
                Surface(
                    color = if (period == null) SoundScapeTheme.colors.surfaceAlt
                    else SoundScapeTheme.colors.primarySoft,
                    shape = MaterialTheme.shapes.medium,
                ) {
                    DiaryIconButton(R.drawable.ic_ss12_calendar_days, R.string.diary_period) { menu = true }
                }
                DropdownMenu(menu, { menu = false }) {
                    Text(stringResource(R.string.diary_period), Modifier.padding(horizontal = 12.dp))
                    DropdownMenuItem(text = { Text(stringResource(R.string.diary_all_dates)) },
                        onClick = { setPeriod(null); menu = false })
                    months.forEach { month ->
                        DropdownMenuItem(text = { Text(month.label()) },
                            onClick = { setPeriod(month.toString()); menu = false })
                    }
                }
            }
        }
    }
}

@Composable
private fun DiaryTab(icon: Int, label: Int, selected: Boolean, modifier: Modifier, select: () -> Unit) {
    Surface(onClick = select, modifier = modifier, shape = MaterialTheme.shapes.small,
        color = if (selected) SoundScapeTheme.colors.surface else SoundScapeTheme.colors.primarySoft) {
        Row(
            Modifier.height(40.dp), horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DiaryIcon(icon, modifier = Modifier.size(16.dp))
            Text(stringResource(label), Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelMedium,
                color = if (selected) SoundScapeTheme.colors.primary else SoundScapeTheme.colors.textMuted,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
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
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        shape = MaterialTheme.shapes.medium,
        color = if (state.failed && !state.offline) MaterialTheme.colorScheme.errorContainer
        else SoundScapeTheme.colors.primarySoft,
    ) {
        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(label), Modifier.weight(1f).padding(vertical = 12.dp),
                style = MaterialTheme.typography.bodySmall)
            if (state.failed && !state.offline) {
                androidx.compose.material3.TextButton(onClick = retry) { Text(stringResource(R.string.diary_retry)) }
            }
        }
    }
}

@Composable
internal fun DiaryMonth(month: YearMonth?, count: Int) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(month?.label() ?: stringResource(R.string.diary_undated), Modifier.weight(1f),
            style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp))
        Text(pluralStringResource(R.plurals.diary_count, count, count), style = MaterialTheme.typography.labelSmall,
            color = SoundScapeTheme.colors.textMuted)
    }
}

@Composable
internal fun DiaryCard(
    record: DiaryRecord, track: String?, open: () -> Unit, cover: @Composable (DiaryRecord, Modifier) -> Unit,
) {
    Surface(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
        color = SoundScapeTheme.colors.surface, contentColor = SoundScapeTheme.colors.text, onClick = open) {
        Column {
            if (record.photoCount > 0) {
                Box(Modifier.fillMaxWidth().height(144.dp).background(SoundScapeTheme.colors.primarySoft)) {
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
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(record.date?.format(diaryDate).orEmpty(), Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall, color = SoundScapeTheme.colors.textMuted)
                    if (record.visibility == Visibility.PRIVATE) {
                        DiaryIcon(R.drawable.ic_lock, modifier = Modifier.size(14.dp).padding(end = 2.dp))
                    }
                    Text(stringResource(record.visibility.label()), style = MaterialTheme.typography.labelSmall,
                        color = SoundScapeTheme.colors.textMuted)
                }
                Text(record.title.ifBlank { stringResource(R.string.diary_untitled) },
                    style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                record.location?.let { DiaryCardLine(R.drawable.ic_map_pin, it) }
                record.body?.takeIf(String::isNotBlank)?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis,
                        color = SoundScapeTheme.colors.textMuted)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        val label = track ?: record.tracks.takeIf { it.isNotEmpty() }?.let {
                            pluralStringResource(R.plurals.diary_tracks, it.size, it.size)
                        }
                        if (label != null) DiaryCardLine(R.drawable.ic_music, label)
                    }
                    DiaryIcon(R.drawable.ic_chevron_right, modifier = Modifier.size(16.dp))
                }
                record.status.label()?.let {
                    Surface(color = SoundScapeTheme.colors.primarySoft, shape = MaterialTheme.shapes.small) {
                        Text(stringResource(it), Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun DiaryCardLine(icon: Int, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        DiaryIcon(icon, modifier = Modifier.size(16.dp))
        Text(text, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodySmall, maxLines = 2,
            overflow = TextOverflow.Ellipsis)
    }
}

internal fun Visibility.label() = when (this) {
    Visibility.PRIVATE -> R.string.diary_private
    Visibility.PUBLIC -> R.string.diary_public
    Visibility.UNLISTED -> R.string.diary_unlisted
}

private fun DiaryRecordStatus.label() = when (this) {
    DiaryRecordStatus.Saved -> null
    DiaryRecordStatus.Draft -> R.string.diary_draft
    DiaryRecordStatus.Pending -> R.string.diary_pending
    DiaryRecordStatus.Conflict -> R.string.diary_conflict
    DiaryRecordStatus.Rejected -> R.string.diary_rejected
}

private fun YearMonth.label() = format(monthFormat).replaceFirstChar { it.titlecase(russian) }
