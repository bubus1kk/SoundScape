package com.soundscape.app.navigation

import com.soundscape.app.presentation.journey.JourneyEditor
import com.soundscape.app.presentation.journey.JourneyOwner
import com.soundscape.app.presentation.journey.add
import com.soundscape.app.presentation.journey.find
import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import com.soundscape.app.core.domain.model.ShareKind
import com.soundscape.app.core.domain.model.ShareTarget
import com.soundscape.app.core.domain.model.Visibility
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.soundscape.app.BuildConfig
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PlaybackTrack
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.repository.SearchCategory
import com.soundscape.app.core.domain.repository.SearchHit
import com.soundscape.app.presentation.generation.LookupState
import com.soundscape.app.presentation.generation.WorkshopLookupPanel
import com.soundscape.app.playback.PlaybackViewModel
import com.soundscape.app.presentation.journey.JourneyActions
import com.soundscape.app.presentation.journey.JourneyContent
import com.soundscape.app.presentation.journey.JourneyForm
import com.soundscape.app.presentation.journey.journeyFailure
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal const val JOURNEY_SEARCH_DEBOUNCE_MS = 350L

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

    val uriHandler = LocalUriHandler.current
    JourneyContent(form, state.editing, state.busy, state.notice, BuildConfig.MAPTILER_API_KEY, JourneyActions(
        back = { controller.popBackStack() },
        edit = { state.editing = true },
        change = { if (!state.busy) { state.form = it; state.notice = null } },
        pick = { music ->
            if (music) state.notice = null
            picker = music
        },
        generate = { confirm = true },
        save = { state.submit(model, scope, { editor.save(owner, form) }, ::done) },
        local = { state.submit(model, scope, { editor.local(owner, form) }) {
            state.form = it
            state.notice = "Черновик сохранён в медиатеке на этом устройстве."
        } },
        delete = { state.submit(model, scope, { editor.delete(owner, form) }) { done(null) } },
        playlist = { controller.openNested(playlistViewerRoute(it, AppDestination.Library.route)) },
        play = { index -> if (model.owns(owner)) playback?.playJourney(form, index) },
        shuffle = { if (model.owns(owner)) playback?.shuffle() },
        share = journeyShare(model, state, form),
        openExternal = { trackId ->
            state.submit(model, scope, { model.playbackSources.resolve(trackId) }) { source ->
                state.openExternalSource(source, uriHandler)
            }
        },
    ))
    if (confirm) com.soundscape.app.presentation.journey.JourneyGenerationSheet(form,
        dismiss = { confirm = false }, proceed = {
            confirm = false
            controller.navigate(GENERATOR_ROUTE)
        })
    picker?.let { music ->
        JourneyPicker(editor, music, form, state.busy, state.notice, { picker = null }) { hit ->
            if (!music) picker = null
            if (state.busy || form.includes(hit, music)) return@JourneyPicker
            state.submit(model, scope, { editor.add(form, hit) }) { state.form = it }
        }
    }
}

private fun JourneySession.openExternalSource(source: PlaybackSource, uriHandler: UriHandler) {
    val link = (source as? PlaybackSource.External)?.uri
    if (link == null || runCatching { uriHandler.openUri(link.toString()) }.isFailure) {
        notice = "Не удалось открыть внешний источник."
    }
}

private fun PlaybackViewModel.playJourney(form: JourneyForm, index: Int) {
    val tracks = form.tracks.filter { it.availability == TrackAvailability.IN_APP }
    val start = form.tracks.take(index).count { it.availability == TrackAvailability.IN_APP }
    if (start in tracks.indices) play(tracks.map { PlaybackTrack(it.id, it.title, it.artist) }, start)
}

@Composable
private fun JourneyPicker(
    editor: JourneyEditor, music: Boolean, form: JourneyForm, busy: Boolean, notice: String?,
    dismiss: () -> Unit, choose: (SearchHit) -> Unit,
) {
    if (music) {
        JourneyMusicPicker(editor, form, busy, notice, dismiss, choose)
        return
    }
    var query by remember { mutableStateOf("") }
    var attempt by remember(query) { mutableStateOf(0) }
    var result by remember(query, attempt) { mutableStateOf<DomainResult<List<SearchHit>>?>(null) }
    LaunchedEffect(query, attempt) {
        if (query.isNotBlank()) {
            delay(JOURNEY_SEARCH_DEBOUNCE_MS)
            result = editor.find(query, false)
        }
    }
    val search = result
    WorkshopLookupPanel(
        title = "Выбрать место",
        category = SearchCategory.PLACE,
        query = query,
        change = { query = it },
        lookup = LookupState(
            items = (search as? DomainResult.Success)?.value.orEmpty().distinctBy { it.id },
            loading = query.isNotBlank() && search == null,
            error = (search as? DomainResult.Failure)?.error,
        ),
        offline = false,
        dismiss = dismiss,
        isSelected = { form.includes(it, false) },
        retry = { attempt++ },
        more = {},
        onPick = choose,
    )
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
    val error = state.notice
    if (error == null) {
        JourneyLoading()
    } else {
        Column(Modifier.padding(16.dp)) {
            TextButton({ controller.popBackStack() }) { Text("Назад") }
            Text(error)
            TextButton({ attempt++ }) { Text("Повторить") }
        }
    }
}

@Composable
internal fun JourneyLoading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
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
