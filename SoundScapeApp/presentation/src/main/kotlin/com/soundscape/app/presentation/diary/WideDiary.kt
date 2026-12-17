package com.soundscape.app.presentation.diary

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButtonVariant
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTopBarShape
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.home.HomeLayout
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val shortDate = DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("ru"))

@Composable
internal fun WideDiaryHeader(layout: HomeLayout, actions: DiaryActions, guest: Boolean, search: () -> Unit) {
    val tablet = layout == HomeLayout.Tablet
    val colors = SoundScapeTheme.colors
    Row(Modifier.fillMaxWidth().background(colors.surface, SoundScapeTopBarShape)
        .heightIn(min = if (tablet) 56.dp else 40.dp)
        .padding(start = if (tablet) 24.dp else 14.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.profile_diary), Modifier.weight(1f), color = colors.text,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = if (tablet) 16.sp else 14.sp))
        if (!guest) DiaryIconButton(R.drawable.ic_search, R.string.diary_search, search)
        DiaryIconButton(R.drawable.ic_user, R.string.home_profile, actions.back)
    }
}

@Composable
internal fun WideDiaryControls(layout: HomeLayout, map: Boolean, change: (Boolean) -> Unit, actions: DiaryActions) {
    val tablet = layout == HomeLayout.Tablet
    val padding = if (tablet) 24.dp else 14.dp
    Column(Modifier.padding(horizontal = padding, vertical = if (tablet) 16.dp else 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.profile_diary), Modifier.weight(1f),
                style = if (tablet) MaterialTheme.typography.titleLarge else MaterialTheme.typography.labelLarge,
                color = SoundScapeTheme.colors.text)
            DiaryIconButton(R.drawable.ic_plus, R.string.diary_create) { actions.navigate(DiaryDestination.Create) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WideDiaryTab(R.string.diary_timeline, !map, tablet) { change(false) }
            WideDiaryTab(R.string.diary_map, map, tablet) { change(true) }
        }
    }
}

@Composable
private fun WideDiaryTab(label: Int, active: Boolean, tablet: Boolean, select: () -> Unit) {
    val colors = SoundScapeTheme.colors
    Surface(onClick = select, shape = CircleShape, color = if (active) colors.primarySoft else colors.surface,
        border = if (active) null else BorderStroke(1.dp, colors.outline)) {
        Text(stringResource(label), Modifier.widthIn(min = 116.dp)
            .padding(horizontal = 24.dp, vertical = if (tablet) 9.dp else 5.dp),
            color = if (active) colors.primary else colors.textMuted, textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = if (tablet) 12.sp else 10.sp))
    }
}

@Composable
internal fun WideDiaryTimeline(
    layout: HomeLayout, months: Map<YearMonth?, List<DiaryRecord>>, list: LazyListState,
    navigate: (DiaryDestination) -> Unit,
) {
    val tablet = layout == HomeLayout.Tablet
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val rows = months.values.flatten()
    val record = rows.firstOrNull { it.id.toString() == selected } ?: rows.first()
    Row(Modifier.fillMaxWidth().padding(horizontal = if (tablet) 24.dp else 14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        LazyColumn(Modifier.weight(1f), state = list) {
            months.forEach { (month, entries) ->
                if (tablet || months.size > 1) item(key = "month/$month") {
                    Text(month?.label() ?: stringResource(R.string.diary_undated), Modifier.padding(bottom = 8.dp),
                        style = MaterialTheme.typography.titleMedium, color = SoundScapeTheme.colors.text)
                }
                items(entries, key = { it.id.toString() }) { entry ->
                    WideDiaryRow(entry, tablet) {
                        if (selected == entry.id.toString()) navigate(entry.destination)
                        else selected = entry.id.toString()
                    }
                }
            }
            if (tablet) item(key = "preview") {
                DiaryPreview(record, Modifier.padding(vertical = 14.dp), navigate)
            }
        }
        if (!tablet) DiaryPreview(record, Modifier.weight(1f).verticalScroll(rememberScrollState()), navigate)
    }
}

@Composable
private fun WideDiaryRow(record: DiaryRecord, tablet: Boolean, select: () -> Unit) {
    val colors = SoundScapeTheme.colors
    val status = record.status.label() ?: if (record.visibility == Visibility.PRIVATE) R.string.diary_personal
        else record.visibility.label()
    val date = record.date?.format(shortDate) ?: stringResource(R.string.diary_undated)
    Surface(onClick = select, modifier = Modifier.fillMaxWidth().padding(bottom = if (tablet) 20.dp else 8.dp),
        color = colors.surface, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.heightIn(min = if (tablet) 96.dp else 58.dp).padding(if (tablet) 18.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(record.title.ifBlank { stringResource(R.string.diary_untitled) }, color = colors.text,
                style = if (tablet) MaterialTheme.typography.labelLarge.copy(fontSize = 16.sp)
                    else MaterialTheme.typography.labelMedium)
            Text("$date · ${stringResource(status)}", color = colors.textMuted,
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun DiaryPreview(record: DiaryRecord, modifier: Modifier, navigate: (DiaryDestination) -> Unit) {
    val colors = SoundScapeTheme.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.diary_selection), style = MaterialTheme.typography.titleMedium,
            color = colors.text)
        val title = record.title.ifBlank { stringResource(R.string.diary_untitled) }
        Text(listOfNotNull(title, record.date?.format(shortDate)).joinToString(" · "),
            style = MaterialTheme.typography.labelLarge, color = colors.text)
        val detail = listOfNotNull(record.location, record.body).filter(String::isNotBlank).joinToString(" · ")
        if (detail.isNotEmpty()) Text(detail, color = colors.textMuted, style = MaterialTheme.typography.bodySmall,
            maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        SoundScapeButton(stringResource(if (record.saved) R.string.diary_open else R.string.diary_resume),
            { navigate(record.destination) }, Modifier.fillMaxWidth(), SoundScapeButtonVariant.Secondary)
    }
}
