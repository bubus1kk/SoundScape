package com.soundscape.app.navigation

import com.soundscape.app.presentation.journey.JourneyEditor
import com.soundscape.app.presentation.journey.JourneyOwner
import com.soundscape.app.presentation.journey.add
import com.soundscape.app.presentation.journey.find
import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import com.soundscape.app.core.domain.model.ShareKind
import com.soundscape.app.core.domain.model.ShareTarget
import com.soundscape.app.core.domain.model.Visibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.soundscape.app.BuildConfig
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.repository.SearchHit
import com.soundscape.app.playback.PlaybackViewModel
import com.soundscape.app.presentation.journey.JourneyActions
import com.soundscape.app.presentation.journey.JourneyContent
import com.soundscape.app.presentation.journey.JourneyForm
import com.soundscape.app.presentation.journey.journeyFailure
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val SEARCH_DEBOUNCE_MS = 350L

internal class JourneySession(val owner: JourneyOwner) {
    var form by mutableStateOf<JourneyForm?>(null)
    var editing by mutableStateOf(false)
    var notice by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)

    fun <T> submit(
        model: JourneyViewModel, scope: kotlinx.coroutines.CoroutineScope,
        request: suspend () -> DomainResult<T>, success: (T) -> Unit,
    ) {
        if (busy || !model.owns(owner)) return
        busy = true
        notice = null
        scope.launch {
            try {
                val result = request()
                if (model.owns(owner)) when (result) {
                    is DomainResult.Failure -> notice = journeyFailure(result.error)
                    is DomainResult.Success -> success(result.value)
                }
            } finally {
                busy = false
            }
        }
    }
}

@Composable
internal fun JourneyWorkspace(
    controller: NavHostController, model: JourneyViewModel, owner: JourneyOwner, id: UUID?,
    draft: Boolean, playback: PlaybackViewModel?,
) {
    val state = remember(owner) { model.workspace(owner) }
    val editor = model.editor
    val scope = rememberCoroutineScope()
    var picker by remember { mutableStateOf<Boolean?>(null) }
    var confirm by remember { mutableStateOf(false) }
    val form = state.form
    if (form == null) {
        LoadJourney(controller, model, state, id, draft)
        return
    }

    fun done(saved: UUID?) {
        controller.previousBackStackEntry?.savedStateHandle?.set("journeyChanged", true)
        controller.popBackStack()
        if (saved != null) controller.navigate("$JOURNEYS_ROUTE/$saved")
    }

    JourneyContent(form, state.editing, state.busy, state.notice, BuildConfig.MAPTILER_API_KEY, JourneyActions(
        back = { controller.popBackStack() },
        edit = { state.editing = true },
        change = { if (!state.busy) { state.form = it; state.notice = null } },
        pick = { picker = it },
        generate = { confirm = true },
        save = { state.submit(model, scope, { editor.save(owner, form) }, ::done) },
        local = { state.submit(model, scope, { editor.local(owner, form) }) {
            state.form = it
            state.notice = "Черновик сохранён в медиатеке на этом устройстве."
        } },
        delete = { state.submit(model, scope, { editor.delete(owner, form) }) { done(null) } },
        playlist = { controller.openNested(playlistViewerRoute(it, AppDestination.Library.route)) },
        play = { index ->
            val tracks = form.tracks.filter { it.availability == TrackAvailability.IN_APP }
            val start = form.tracks.take(index).count { it.availability == TrackAvailability.IN_APP }
            if (model.owns(owner) && start in tracks.indices) {
                playback?.play(tracks.map { PlaybackTrack(it.id, it.title, it.artist) }, start)
            }
        },
        shuffle = { if (model.owns(owner)) playback?.shuffle() },
        share = journeyShare(model, state, form),
    ))
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Генерация по маршруту") },
        text = { Text("Публичные места маршрута будут переданы генератору. " +
            "Новая подборка заменит текущую в редакторе.") },
        confirmButton = { TextButton({
            confirm = false
            state.submit(model, scope, { editor.generate(owner, form) }) {
                state.form = form.copy(tracks = it)
                state.notice = "Подборка готова · ${it.size} из 10"
            }
        }) { Text("Сгенерировать") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Отмена") } })
    picker?.let { music ->
        JourneyPicker(editor, music, form, { picker = null }) { hit ->
            picker = null
            state.submit(model, scope, { editor.add(form, hit) }) { state.form = it }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JourneyPicker(
    editor: JourneyEditor, music: Boolean, form: JourneyForm, dismiss: () -> Unit, choose: (SearchHit) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<DomainResult<List<SearchHit>>?>(null) }
    LaunchedEffect(query) {
        result = null
        if (query.isNotBlank()) {
            delay(SEARCH_DEBOUNCE_MS)
            result = editor.find(query, music)
        }
    }
    ModalBottomSheet(onDismissRequest = dismiss) {
        Column(Modifier.padding(16.dp)) {
            Text(if (music) "Музыка из каталога" else "Добавить место")
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(if (music) "Название или исполнитель" else "Название места") })
            when (val state = result) {
                null -> if (query.isNotBlank()) CircularProgressIndicator()
                is DomainResult.Failure -> Text(journeyFailure(state.error))
                is DomainResult.Success -> LazyColumn {
                    if (state.value.isEmpty()) item { Text("Ничего не найдено") }
                    items(state.value) { hit ->
                        val selected = form.includes(hit, music)
                        Text(hit.title + (hit.subtitle?.let { " · $it" } ?: "") + if (selected) " · Добавлено" else "",
                            Modifier.fillMaxWidth().clickable(enabled = !selected) { choose(hit) }.padding(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun LoadJourney(
    controller: NavHostController, model: JourneyViewModel, state: JourneySession, id: UUID?, draft: Boolean,
) {
    val owner = state.owner
    val editor = model.editor
    var attempt by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        if (state.form == null) {
            state.notice = null
            state.editing = draft || id == null
            val result = if (id == null) DomainResult.Success(JourneyForm()) else editor.load(owner, id, draft)
            if (model.owns(owner)) when (result) {
                is DomainResult.Success -> state.form = result.value
                is DomainResult.Failure -> state.notice = journeyFailure(result.error)
            }
        }
    }
    if (state.form == null) {
        Column(Modifier.padding(16.dp)) {
            TextButton({ controller.popBackStack() }) { Text("Назад") }
            if (state.notice == null) CircularProgressIndicator() else {
                Text(state.notice.orEmpty())
                TextButton({ attempt++ }) { Text("Повторить") }
            }
        }
    }
}

private fun JourneyForm.includes(hit: SearchHit, music: Boolean) =
    if (music) tracks.any { it.id == hit.id }
    else stops.any { it.stop.id == hit.id && it.stop.kind.name == (hit.placeKind?.name ?: "PLACE") }

@Composable
private fun journeyShare(model: JourneyViewModel, state: JourneySession, form: JourneyForm): (() -> Unit)? {
    if (form.visibility == Visibility.PRIVATE || form.revision == null || state.editing) return null
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val target = ShareTarget(ShareKind.JOURNEY, form.id)
    fun send(path: String) {
        if (model.owns(state.owner)) {
            val url = BuildConfig.SUPABASE_URL.trimEnd('/') + "/functions/v1/v1-open-share" + path
            val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url)
            context.startActivity(Intent.createChooser(intent, null))
        }
    }
    return {
        if (form.visibility == Visibility.PUBLIC) send("/share/JOURNEY/${form.id}")
        else state.submit(model, scope, { model.shares.create(target) }) { send(it.routePath) }
    }
}
