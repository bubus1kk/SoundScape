package com.soundscape.app.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import com.soundscape.app.core.domain.model.JourneyRouteStatus
import com.soundscape.app.core.domain.model.JourneyStop
import com.soundscape.app.core.domain.model.JourneyStopKind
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

internal fun NavGraphBuilder.installJourneyRoutes(controller: NavHostController) {
    composable(JOURNEYS_ROUTE) { JourneyScreen(controller, null) }
    composable(JOURNEY_DETAIL) { entry ->
        val raw = entry.arguments?.getString("journeyId")
        val id = raw?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        if (id == null) {
            JourneyFrame(controller) { Text(stringResource(R.string.journeys_missing)) }
        } else {
            JourneyScreen(controller, id)
        }
    }
}

internal data class JourneyOwner(val id: UUID, val identity: UUID)

@HiltViewModel
internal class JourneyViewModel @Inject constructor(
    private val session: ProfileSession,
    private val journeys: MusicJourneys,
    private val places: PlaceCards,
    private val pins: MusicPins,
) : ViewModel() {
    val account = session.accountId
    val identity = session.signInIdentity

    suspend fun restore() = session.restore()

    fun owns(owner: JourneyOwner) = owner.id == account.value && owner.identity == identity.value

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

    suspend fun detail(owner: JourneyOwner, id: UUID): DomainResult<MusicJourney> {
        if (!owns(owner)) return DomainResult.Failure(DomainError.Unauthenticated)
        return when (val result = journeys.get(id)) {
            is DomainResult.Failure -> result
            is DomainResult.Success -> {
                if (owns(owner) && result.value.ownerId == owner.id && result.value.id == id) result
                else DomainResult.Failure(DomainError.NotFound)
            }
        }
    }

    suspend fun stopTitle(owner: JourneyOwner, stop: JourneyStop): String? {
        if (!owns(owner)) return null
        val title = when (stop.kind) {
            JourneyStopKind.PLACE -> (places.getPlace(stop.id) as? DomainResult.Success)?.value?.title
            JourneyStopKind.PIN -> (pins.get(stop.id) as? DomainResult.Success)?.value?.title
        }
        return title?.takeIf { owns(owner) }
    }
}

@Composable
private fun JourneyScreen(controller: NavHostController, id: UUID?) {
    val model: JourneyViewModel = hiltViewModel()
    val account by model.account.collectAsStateWithLifecycle()
    val identity by model.identity.collectAsStateWithLifecycle()
    var restored by remember { mutableStateOf(false) }
    LaunchedEffect(model) {
        model.restore()
        restored = true
    }
    val owner = account?.let { ownerId -> identity?.let { JourneyOwner(ownerId, it) } }
    JourneyFrame(controller) {
        when {
            !restored -> CircularProgressIndicator()
            owner == null -> SoundScapeButton(stringResource(R.string.journeys_sign_in),
                { controller.openProfileRoute(ProfileNavigation.SignIn) })
            else -> key(owner.id, owner.identity) {
                if (id == null) JourneyList(model, owner) {
                    if (model.owns(owner)) controller.openProfileRoute("$JOURNEYS_ROUTE/$it")
                } else JourneyDetail(model, owner, id) {
                    if (model.owns(owner)) {
                        controller.openProfileRoute(playlistViewerRoute(it, AppDestination.Library.route))
                    }
                }
            }
        }
    }
}

@Composable
private fun JourneyFrame(controller: NavHostController, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SoundScapeButton(stringResource(R.string.journeys_back), { controller.popBackStack() }, compact = true)
        Text(stringResource(R.string.journeys_title), style = MaterialTheme.typography.headlineSmall)
        content()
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
        is DomainResult.Success -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.value.items.isEmpty()) item { Text(stringResource(R.string.journeys_empty)) }
            items(state.value.items, key = { it.id.toString() }) { journey ->
                SoundScapeButton(journey.title, { open(journey.id) }, Modifier.fillMaxWidth())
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
private fun JourneyDetail(model: JourneyViewModel, owner: JourneyOwner, id: UUID, playlist: (UUID) -> Unit) {
    var retry by remember { mutableIntStateOf(0) }
    val result = key(id, retry) {
        val value by produceState<DomainResult<MusicJourney>?>(null) { this.value = model.detail(owner, id) }
        value
    }
    when (val state = result) {
        null -> CircularProgressIndicator()
        is DomainResult.Failure -> JourneyError(state.error) { retry++ }
        is DomainResult.Success -> JourneyStops(state.value, model, owner, playlist)
    }
}

@Composable
private fun JourneyStops(
    journey: MusicJourney, model: JourneyViewModel, owner: JourneyOwner, playlist: (UUID) -> Unit) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text(journey.title, style = MaterialTheme.typography.titleLarge) }
        if (journey.route?.status == JourneyRouteStatus.NEEDS_EDIT) item {
            Text(stringResource(R.string.journeys_incomplete))
        }
        itemsIndexed(journey.stops) { index, stop ->
            val title by produceState<String?>(null, stop) { this.value = model.stopTitle(owner, stop) }
            val fallback = if (stop.kind == JourneyStopKind.PLACE) R.string.journeys_unknown_place
            else R.string.journeys_unknown_pin
            Text(stringResource(R.string.journeys_stop_line, index + 1, title ?: stringResource(fallback)))
        }
        journey.playlistId?.let { id ->
            item { SoundScapeButton(stringResource(R.string.journeys_playlist), { playlist(id) }) }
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
