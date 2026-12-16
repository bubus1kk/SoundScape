package com.soundscape.app.presentation.diary

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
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
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Surface(color = SoundScapeTheme.colors.primarySoft, shape = MaterialTheme.shapes.medium) {
            Row(Modifier.padding(4.dp)) {
                DiaryTab(R.drawable.ic_ss02_list, R.string.diary_timeline, !map, Modifier.weight(1f)) {
                    changeMode(false)
                }
                DiaryTab(R.drawable.ic_map, R.string.diary_map, map, Modifier.weight(1f)) { changeMode(true) }
            }
        }
        DiarySearchBar(search, openSearch, text, edit, period, setPeriod, months)
    }
}

@Composable
internal fun DiarySearchBar(
    search: Boolean, openSearch: () -> Unit, text: String, edit: (String) -> Unit, period: String?,
    setPeriod: (String?) -> Unit, months: List<YearMonth>,
) {
    var menu by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        if (search) {
            Surface(
                modifier = Modifier.weight(1f).padding(end = 4.dp).heightIn(min = 44.dp)
                    .border(1.dp, SoundScapeTheme.colors.outline, MaterialTheme.shapes.medium),
                color = SoundScapeTheme.colors.surface,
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
            Text(stringResource(R.string.diary_caption), Modifier.weight(1f).padding(start = 4.dp),
                color = SoundScapeTheme.colors.textMuted, style = MaterialTheme.typography.bodySmall)
            DiaryIconButton(R.drawable.ic_search, R.string.diary_search, openSearch)
        }
        Box {
            Surface(
                color = if (period == null) SoundScapeTheme.colors.background
                else SoundScapeTheme.colors.primarySoft,
                shape = MaterialTheme.shapes.medium,
            ) {
                DiaryIconButton(R.drawable.ic_ss12_calendar_days, R.string.diary_period) { menu = true }
            }
            DropdownMenu(menu, { menu = false }, containerColor = SoundScapeTheme.colors.surface,
                shape = MaterialTheme.shapes.medium) {
                Text(stringResource(R.string.diary_period), Modifier.padding(12.dp),
                    style = MaterialTheme.typography.labelMedium)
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

@Composable
private fun DiaryTab(icon: Int, label: Int, selected: Boolean, modifier: Modifier, select: () -> Unit) {
    Surface(onClick = select, modifier = modifier, shape = MaterialTheme.shapes.small,
        color = if (selected) SoundScapeTheme.colors.surface else SoundScapeTheme.colors.primarySoft) {
        Row(
            Modifier.height(40.dp), horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DiaryIcon(icon, modifier = Modifier.size(18.dp),
                tint = if (selected) SoundScapeTheme.colors.primary else SoundScapeTheme.colors.textMuted)
            Text(stringResource(label), Modifier.padding(start = 6.dp),
                style = if (selected) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodySmall,
                color = if (selected) SoundScapeTheme.colors.primary else SoundScapeTheme.colors.textMuted,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun DiaryMonth(month: YearMonth?, count: Int) {
    Row(Modifier.fillMaxWidth().heightIn(min = 34.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(month?.label() ?: stringResource(R.string.diary_undated), Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium, color = SoundScapeTheme.colors.text)
        Text(pluralStringResource(R.plurals.diary_count, count, count),
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
            color = SoundScapeTheme.colors.textMuted)
    }
}

internal fun Visibility.label() = when (this) {
    Visibility.PRIVATE -> R.string.diary_private
    Visibility.PUBLIC -> R.string.diary_public
    Visibility.UNLISTED -> R.string.diary_unlisted
}

internal fun DiaryRecordStatus.label() = when (this) {
    DiaryRecordStatus.Saved -> null
    DiaryRecordStatus.Draft -> R.string.diary_draft
}

internal fun YearMonth.label() = format(monthFormat).replaceFirstChar { it.titlecase(russian) }
