package com.soundscape.app.navigation

import com.soundscape.app.presentation.journey.JourneyEditor
import com.soundscape.app.presentation.journey.JourneyOwner
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import com.soundscape.app.core.domain.repository.PlaylistReader
import com.soundscape.app.core.domain.repository.TrackCatalog
import com.soundscape.app.core.domain.repository.PlaylistGenerator
import com.soundscape.app.core.domain.repository.GlobalSearchRepository
import com.soundscape.app.core.domain.repository.LocalContentDrafts
import com.soundscape.app.playback.PlaybackViewModel
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import com.soundscape.app.R
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MusicJourney
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.repository.ContentScope
import com.soundscape.app.core.domain.repository.MusicJourneys
import com.soundscape.app.core.domain.repository.MusicPins
import com.soundscape.app.core.domain.repository.PlaceCards
import com.soundscape.app.core.domain.repository.ProfileSession
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject

internal const val JOURNEYS_ROUTE = "profile/journeys"
private const val JOURNEY_DETAIL = "$JOURNEYS_ROUTE/{journeyId}"

internal fun NavGraphBuilder.installJourneyRoutes(
    controller: NavHostController, playback: PlaybackViewModel?, chrome: @Composable (@Composable () -> Unit) -> Unit,
) {
    composable(JOURNEYS_ROUTE) { chrome { JourneyScreen(controller, null, playback) } }
    composable("$JOURNEYS_ROUTE/new") { JourneyScreen(controller, null, playback, creating = true) }
    composable("$JOURNEYS_ROUTE/draft/{id}") { entry ->
        val id = entry.arguments?.getString("id")?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        if (id != null) JourneyScreen(controller, id, playback, draft = true)
    }
    composable(JOURNEY_DETAIL) { entry ->
        val raw = entry.arguments?.getString("journeyId")
        val id = raw?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        if (id == null) {
            JourneyFrame(controller) { Text(stringResource(R.string.journeys_missing)) }
        } else {
            chrome { JourneyScreen(controller, id, playback) }
        }
    }
}

@HiltViewModel
internal class JourneyViewModel @Inject constructor(
    private val session: ProfileSession,
    private val journeys: MusicJourneys,
    private val places: PlaceCards,
    private val pins: MusicPins,
    private val reader: PlaylistReader,
    catalog: TrackCatalog,
    generator: PlaylistGenerator,
    search: GlobalSearchRepository,
    drafts: LocalContentDrafts,
    val shares: com.soundscape.app.core.domain.repository.ShareRepository,
    val playbackSources: com.soundscape.app.core.domain.repository.PlaybackSourceResolver,
) : ViewModel() {
    val account = session.accountId
    val identity = session.signInIdentity

    suspend fun restore() = session.restore()

    fun owns(owner: JourneyOwner) = owner.id == account.value && owner.identity == identity.value

    suspend fun listPlaylist(owner: JourneyOwner, id: UUID): com.soundscape.app.core.domain.model.Playlist? {
        if (!owns(owner)) return null
        val result = reader.get(id)
        return (result as? DomainResult.Success)?.value?.takeIf { owns(owner) }
    }

    suspend fun list(owner: JourneyOwner, page: PageRequest): DomainResult<Page<MusicJourney>> {
        if (!owns(owner)) return DomainResult.Failure(DomainError.Unauthenticated)
        return when (val result = journeys.list(ContentScope.MINE, page)) {
            is DomainResult.Failure -> result
            is DomainResult.Success -> {
                if (owns(owner) && result.value.items.all { it.ownerId == owner.id }) result
                else DomainResult.Failure(DomainError.Unauthenticated)
            }
        }
    }

    private var workspace: JourneySession? = null

    fun workspace(owner: JourneyOwner) = workspace?.takeIf { it.owner == owner }
        ?: JourneySession(owner).also { workspace = it }

    val editor = JourneyEditor(session, journeys, places, pins, reader, catalog, generator, search, drafts)

}

@Composable
private fun JourneyScreen(
    controller: NavHostController, id: UUID?, playback: PlaybackViewModel?,
    creating: Boolean = false, draft: Boolean = false,
) {
    val model: JourneyViewModel = hiltViewModel()
    val account by model.account.collectAsStateWithLifecycle()
    val identity by model.identity.collectAsStateWithLifecycle()
    var restored by remember { mutableStateOf(false) }
    LaunchedEffect(model) {
        model.restore()
        restored = true
    }
    val owner = account?.let { ownerId -> identity?.let { JourneyOwner(ownerId, it) } }
    val workspace = creating || id != null
    if (!restored && workspace) {
        JourneyLoading()
    } else if (restored && owner != null && workspace) {
        key(owner) { JourneyWorkspace(controller, model, owner, id, draft, playback) }
    } else JourneyFrame(controller, listScreen = !workspace) {
        when {
            !restored -> CircularProgressIndicator()
            owner == null -> SoundScapeButton(stringResource(R.string.journeys_sign_in),
                { controller.openProfileRoute(ProfileNavigation.SignIn) })
            else -> key(owner.id, owner.identity) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f).fillMaxWidth()) {
                        JourneyList(model, owner) {
                            if (model.owns(owner)) controller.openProfileRoute("$JOURNEYS_ROUTE/$it")
                        }
                    }
                    SoundScapeButton("Создать путешествие", { controller.navigate("$JOURNEYS_ROUTE/new") },
                        Modifier.fillMaxWidth(), leadingIcon = {
                            androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(
                                com.soundscape.app.presentation.R.drawable.ic_plus), null)
                        })
                }
            }
        }
    }
}

@Composable
private fun JourneyFrame(
    controller: NavHostController, listScreen: Boolean = false,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    if (listScreen) JourneyListFrame({ controller.popBackStack() }, content)
    else {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SoundScapeButton(stringResource(R.string.journeys_back), { controller.popBackStack() }, compact = true)
            Text(stringResource(R.string.journeys_title), style = MaterialTheme.typography.headlineSmall)
            content()
        }
    }
}

@Composable
private fun JourneyList(model: JourneyViewModel, owner: JourneyOwner, open: (UUID) -> Unit) {
    var offset by rememberSaveable { mutableIntStateOf(0) }
    var retry by remember { mutableIntStateOf(0) }
    val request = PageRequest(offset = offset)
    val result = key(offset, retry) {
        val value by produceState<DomainResult<Page<MusicJourney>>?>(null) { this.value = model.list(owner, request) }
        value
    }
    when (val state = result) {
        null -> CircularProgressIndicator()
        is DomainResult.Failure -> JourneyError(state.error) { retry++ }
        is DomainResult.Success -> LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (state.value.items.isEmpty()) item { Text(stringResource(R.string.journeys_empty)) }
            items(state.value.items, key = { it.id.toString() }) { journey ->
                JourneyListCard(journey, model, owner) { open(journey.id) }
            }
            if (offset > 0) item {
                SoundScapeButton(stringResource(R.string.journeys_previous), { offset -= request.limit })
            }
            if (state.value.hasMore) item {
                SoundScapeButton(stringResource(R.string.journeys_next), { offset += request.limit })
            }
        }
    }
}

@Composable
private fun JourneyError(error: DomainError, retry: () -> Unit) {
    val message = when (error) {
        DomainError.NotFound, DomainError.Forbidden -> R.string.journeys_missing
        DomainError.Network -> R.string.journeys_offline
        else -> R.string.journeys_error
    }
    Text(stringResource(message))
    SoundScapeButton(stringResource(R.string.journeys_retry), retry)
}
