package com.soundscape.app.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.repository.SearchHit
import com.soundscape.app.presentation.R
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val HISTORY_PLACEHOLDER_ROWS = 6

internal const val LISTENING_HISTORY_ROUTE = "settings/listening-history"

@Composable
internal fun ListeningHistoryRoute(openArtist: ((SearchHit) -> Unit)? = null, back: () -> Unit) {
    val model: ListeningHistoryViewModel = hiltViewModel()
    val account by model.account.collectAsStateWithLifecycle()
    val signIn by model.signIn.collectAsStateWithLifecycle()
    val loaded by model.state.collectAsStateWithLifecycle()
    val offline by model.offline.collectAsStateWithLifecycle(false)
    val position by model.position.collectAsStateWithLifecycle()
    val actionError by model.actionError.collectAsStateWithLifecycle()
    val scope = account.localScope()
    val state = loaded?.takeIf { it.scope == scope && it.signIn == signIn }
    key(account, signIn) {
        var settings by remember { mutableStateOf(false) }
        var confirm by remember { mutableStateOf(false) }
        var selected by remember { mutableStateOf<HistoryRow?>(null) }
        Column(Modifier.fillMaxSize().background(SoundScapeTheme.colors.background)) {
            HistoryHeader(back, state != null) { settings = true }
            key(position) {
                HistoryList(state, offline, state != null && actionError == scope, position,
                    model::previous, model::next, { selected = it }, model::retry)
            }
        }
        if (settings && state != null) {
            HistorySettingsSheet(state.enabled, { settings = false }, { model.setEnabled(scope, it, signIn) }) {
                settings = false
                confirm = true
            }
        }
        selected?.let { row ->
            val artist = if (openArtist != null && !offline && state != null) {
                val catalog: ArtistTracksViewModel = hiltViewModel()
                key(row.track.id) {
                    val hit by produceState<SearchHit?>(null, catalog, row.track.id) {
                        value = (catalog.primaryArtist(row.track.id) as? DomainResult.Success)?.value
                    }
                    hit
                }
            } else null
            HistoryActionsSheet(row, { selected = null }, { model.play(scope, row, signIn) },
                artist?.let { hit -> openArtist?.let { { it(hit) } } }) {
                model.delete(scope, row, signIn)
            }
        }
        if (confirm && state != null) {
            HistoryClearDialog({ confirm = false }) {
                confirm = false
                model.clear(scope, signIn)
            }
        }
    }
}

@Composable
internal fun HistoryHeader(back: () -> Unit, enabled: Boolean, settings: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 16.dp)) {
        IconButton(back, Modifier.align(Alignment.CenterStart)) {
            HistoryIcon(R.drawable.ic_ss03_chevron_left, "Назад")
        }
        Text("История прослушивания", Modifier.align(Alignment.Center),
            style = MaterialTheme.typography.labelLarge, color = SoundScapeTheme.colors.text)
        IconButton(settings, Modifier.align(Alignment.CenterEnd), enabled = enabled) {
            HistoryIcon(R.drawable.ic_ss02_ellipsis_vertical, "Управление историей")
        }
    }
}

@Composable
internal fun HistoryList(
    state: HistoryState?,
    offline: Boolean,
    actionError: Boolean,
    position: Int,
    previous: () -> Unit,
    next: () -> Unit,
    select: (HistoryRow) -> Unit,
    retry: () -> Unit = {},
) {
    val colors = SoundScapeTheme.colors
    val page = state?.retained
    val rows = page?.items.orEmpty()
    val failed = state?.page is DomainResult.Failure
    val zone = ZoneId.systemDefault()
    val dates = remember(rows, zone) { rows.map { it.event.playedAt.atZone(zone).toLocalDate() } }
    LazyColumn(Modifier.fillMaxWidth().testTag("listening-history")) {
        item {
            Column(Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                HistoryNotices(state, offline, actionError)
            }
        }
        item {
            Spacer(Modifier.fillMaxWidth().height(26.dp).drawBehind {
                val stroke = 1.dp.toPx()
                clipRect {
                    drawRoundRect(colors.outline, topLeft = Offset(stroke / 2, stroke / 2),
                        size = Size(size.width - stroke, size.height * 2),
                        cornerRadius = CornerRadius(24.dp.toPx()), style = Stroke(stroke))
                }
            })
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 5.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("Недавно прослушанное", Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge, color = colors.text)
                if (state != null) Text(historyCount(rows.size, page?.hasMore == true),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp), color = colors.textMuted)
            }
        }
        when {
            state == null -> {
                item { HistoryPlaceholderTitle() }
                items(HISTORY_PLACEHOLDER_ROWS) { HistoryPlaceholderRow() }
            }
            rows.isEmpty() -> item { HistoryEmpty(state, failed, retry) }
        }
        itemsIndexed(rows, key = { _, row -> row.event.id }) { index, row ->
            if (index == 0 || dates[index - 1] != dates[index]) {
                Text(historyDate(dates[index], LocalDate.now(zone)),
                    Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp),
                    style = MaterialTheme.typography.labelLarge, color = colors.text)
            }
            HistoryEntry(row, zone) { select(row) }
        }
        item {
            Row(Modifier.padding(horizontal = 16.dp)) {
                if (position > 0) TextButton(previous) { Text("Предыдущие") }
                if (page?.hasMore == true) TextButton(next) { Text("Следующие") }
            }
        }
    }
}

@Composable
private fun HistoryEntry(row: HistoryRow, zone: ZoneId, actions: () -> Unit) {
    val colors = SoundScapeTheme.colors
    val title = row.track.title ?: stringResource(com.soundscape.app.R.string.history_unknown_track)
    Column(Modifier.padding(horizontal = 19.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 65.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.labelLarge, color = colors.text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                row.track.artist?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = colors.textMuted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Text(historyTime(row, zone), style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
            IconButton(actions, Modifier.padding(start = 13.dp)) {
                Icon(painterResource(R.drawable.ic_ss02_ellipsis_vertical), "Действия: $title",
                    Modifier.size(24.dp), tint = colors.textMuted)
            }
        }
        HorizontalDivider(color = colors.outline.copy(alpha = 0.35f))
    }
}

@Composable
internal fun HistoryIcon(icon: Int, description: String? = null) {
    Icon(painterResource(icon), description, Modifier.size(24.dp), tint = SoundScapeTheme.colors.text)
}

private fun historyDate(date: LocalDate, today: LocalDate): String {
    val formatted = date.format(DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("ru")))
    return when (date) {
        today -> "Сегодня · $formatted"
        today.minusDays(1) -> "Вчера · $formatted"
        else -> formatted
    }
}

internal fun historyPlayedAt(row: HistoryRow): String {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val date = row.event.playedAt.atZone(zone).toLocalDate()
    val day = when (date) {
        today -> "сегодня"
        today.minusDays(1) -> "вчера"
        else -> historyDate(date, today)
    }
    return "$day, ${historyTime(row, zone)}"
}

internal fun historyTime(row: HistoryRow, zone: ZoneId = ZoneId.systemDefault()): String =
    row.event.playedAt.atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm"))

private fun historyCount(count: Int, more: Boolean): String {
    val label = when {
        more || count % 100 in 11..14 -> "записей"
        count % 10 == 1 -> "запись"
        count % 10 in 2..4 -> "записи"
        else -> "записей"
    }
    return "${if (more) "$count+" else count} $label"
}
