package com.soundscape.app.presentation.diary

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTopBarShape
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.home.HomeLayout
import java.time.YearMonth

@Composable
fun DiaryScreen(
    state: DiaryScreenState,
    actions: DiaryActions,
    mapKey: String,
    cover: @Composable (DiaryRecord, Modifier) -> Unit,
    track: @Composable (DiaryRecord) -> String?,
    layout: HomeLayout = HomeLayout.Portrait,
) {
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val listState = rememberLazyListState()
    val mapState = rememberSaveableStateHolder()
    var map by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    var period by rememberSaveable { mutableStateOf<String?>(null) }
    val chronology = diaryChronology(state.records, diaryFilter(text, period?.let(YearMonth::parse)))
    val colors = SoundScapeTheme.colors
    Column(Modifier.fillMaxSize().background(colors.background)) {
        val wide = layout != HomeLayout.Portrait
        if (wide) WideDiaryHeader(layout, actions, state.guest) { search = !search }
        else DiaryHeader(state.guest, actions)
        if (state.showUnavailable) {
            DiaryUnavailable(state, actions, Modifier.weight(1f))
        } else if (state.records.isEmpty() && !showSearch(false, text, period)) {
            DiaryMessage(R.drawable.ic_book_open, R.string.diary_empty, R.string.diary_empty_hint,
                Modifier.weight(1f), R.string.diary_create) { actions.navigate(DiaryDestination.Create) }
        } else {
            fun resetViewport() {
                mapState.removeState("map")
                listState.requestScrollToItem(0)
            }
            val months = diaryChronology(state.records, diaryFilter("", null)).keys.filterNotNull()
            val edit: (String) -> Unit = { text = it; resetViewport() }
            val pick: (String?) -> Unit = { period = it; resetViewport() }
            val changeMode: (Boolean) -> Unit = { focus.clearFocus(); map = it }
            if (wide) {
                WideDiaryControls(layout, map, changeMode, actions)
                if (showSearch(search, text, period)) {
                    Box(Modifier.padding(horizontal = 16.dp)) {
                        DiarySearchBar(true, {}, text, edit, period, pick, months)
                    }
                }
            } else DiaryControls(map, changeMode, search, { search = true }, text, edit, period, pick, months)
            DiaryRefreshNotice(state, actions.retry)
            when {
                chronology.isEmpty() -> DiaryMessage(null, R.string.diary_no_results, R.string.diary_no_results_hint,
                    Modifier.weight(1f), R.string.diary_reset, outlined = true) {
                    focus.clearFocus()
                    text = ""
                    period = null
                    resetViewport()
                }
                map -> mapState.SaveableStateProvider("map") {
                    DiaryMap(chronology.values.flatten(), mapKey, state.offline, actions.navigate,
                        Modifier.weight(1f)) { map = false }
                }
                wide -> WideDiaryTimeline(layout, chronology, listState, actions.navigate)
                else -> PhoneTimeline(chronology, listState, actions, cover, track, Modifier.weight(1f))
            }
        }
    }
}

private val DiaryScreenState.showUnavailable: Boolean
    get() = guest || records.isEmpty() && unavailable

private fun showSearch(search: Boolean, text: String, period: String?) =
    search || text.isNotEmpty() || period != null

@Composable
private fun PhoneTimeline(
    chronology: Map<YearMonth?, List<DiaryRecord>>, listState: androidx.compose.foundation.lazy.LazyListState,
    actions: DiaryActions, cover: @Composable (DiaryRecord, Modifier) -> Unit,
    track: @Composable (DiaryRecord) -> String?, modifier: Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
        state = listState,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        chronology.forEach { (month, records) ->
            item(key = "month/$month") { DiaryMonth(month, records.size) }
            items(records, key = { it.id.toString() }) { record ->
                DiaryCard(record, track(record), { actions.navigate(record.destination) }, cover)
            }
        }
    }
}

@Composable
private fun DiaryHeader(guest: Boolean, actions: DiaryActions) {
    Row(
        Modifier.fillMaxWidth().height(56.dp).background(SoundScapeTheme.colors.surface, SoundScapeTopBarShape)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DiaryIconButton(R.drawable.ic_ss03_chevron_left, R.string.diary_back, actions.back)
        Text(stringResource(R.string.profile_diary), Modifier.weight(1f), textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 16.sp), color = SoundScapeTheme.colors.text)
        IconButton(onClick = { actions.navigate(DiaryDestination.Create) }, enabled = !guest) {
            if (!guest) DiaryIcon(R.drawable.ic_plus, R.string.diary_create)
        }
    }
}

@Composable
private fun DiaryUnavailable(state: DiaryScreenState, actions: DiaryActions, modifier: Modifier) {
    when {
        state.guest -> DiaryMessage(R.drawable.ic_lock, R.string.diary_guest, R.string.diary_guest_hint,
            modifier, R.string.diary_sign_in, action = actions.signIn)
        state.loading -> DiaryLoading(modifier)
        state.offline -> DiaryMessage(R.drawable.ic_offline, R.string.diary_no_cache,
            R.string.diary_no_cache_hint, modifier)
        else -> DiaryMessage(R.drawable.ic_alert, R.string.diary_error, R.string.diary_error_hint,
            modifier, R.string.diary_retry, action = actions.retry)
    }
}

@Composable
internal fun DiaryLoading(modifier: Modifier) {
    val colors = SoundScapeTheme.colors
    Column(
        modifier.fillMaxWidth().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.diary_loading), Modifier.weight(1f), color = colors.text,
                style = MaterialTheme.typography.titleSmall)
            CircularProgressIndicator(Modifier.size(20.dp))
        }
        Box(Modifier.fillMaxWidth(LOADING_MONTH_WIDTH).height(18.dp)
            .background(colors.primarySoft, MaterialTheme.shapes.small))
        Surface(color = colors.surface, shape = MaterialTheme.shapes.medium) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.fillMaxWidth().height(144.dp).background(colors.primarySoft))
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    loadingCardWidths.forEach { width ->
                        Box(Modifier.fillMaxWidth(width).height(12.dp)
                            .background(colors.primarySoft, MaterialTheme.shapes.small))
                    }
                }
            }
        }
    }
}
@Composable
internal fun DiaryMessage(
    icon: Int?, title: Int, hint: Int, modifier: Modifier, button: Int? = null,
    outlined: Boolean = false, action: () -> Unit = {},
) {
    Box(modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        Surface(
            modifier = Modifier.widthIn(max = 328.dp),
            color = if (icon == null) SoundScapeTheme.colors.background else SoundScapeTheme.colors.surface,
            contentColor = SoundScapeTheme.colors.text,
            shape = MaterialTheme.shapes.large,
        ) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(26.dp),
            ) {
                if (icon != null) {
                    Surface(color = SoundScapeTheme.colors.primarySoft, shape = MaterialTheme.shapes.medium) {
                        Box(Modifier.size(68.dp), contentAlignment = Alignment.Center) {
                            DiaryIcon(icon, modifier = Modifier.size(24.dp))
                        }
                    }
                }
                Text(stringResource(title), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(hint), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall,
                    color = SoundScapeTheme.colors.textMuted)
                if (button != null) {
                    val variant = if (outlined) {
                        com.soundscape.app.core.designsystem.ui.components.SoundScapeButtonVariant.Outlined
                    } else com.soundscape.app.core.designsystem.ui.components.SoundScapeButtonVariant.Primary
                    SoundScapeButton(stringResource(button), action, Modifier.fillMaxWidth(), variant,
                        outlineColor = SoundScapeTheme.colors.outline)
                }
            }
        }
    }
}

@Composable
internal fun DiaryIcon(
    icon: Int, description: Int? = null, modifier: Modifier = Modifier.size(20.dp),
    tint: Color = SoundScapeTheme.colors.primary,
) {
    Icon(painterResource(icon), description?.let { stringResource(it) }, modifier,
        tint = tint)
}

@Composable
internal fun DiaryIconButton(icon: Int, description: Int, click: () -> Unit) {
    val navigation = description == R.string.diary_back || description == R.string.entry_actions
    val colors = SoundScapeTheme.colors
    IconButton(onClick = click) {
        DiaryIcon(icon, description, tint = if (navigation) colors.text else colors.primary)
    }
}

private const val LOADING_MONTH_WIDTH = 0.5f
private const val LOADING_DATE_WIDTH = 0.35f
private const val LOADING_TITLE_WIDTH = 0.65f
private const val LOADING_PLACE_WIDTH = 0.45f
private const val LOADING_DESCRIPTION_WIDTH = 0.9f
private val loadingCardWidths = listOf(
    LOADING_DATE_WIDTH, LOADING_TITLE_WIDTH, LOADING_PLACE_WIDTH, LOADING_DESCRIPTION_WIDTH,
)
