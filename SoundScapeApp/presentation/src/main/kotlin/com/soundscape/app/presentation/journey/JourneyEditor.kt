package com.soundscape.app.presentation.journey

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GenerationRequest
import com.soundscape.app.core.domain.model.JourneyInput
import com.soundscape.app.core.domain.model.JourneyStop
import com.soundscape.app.core.domain.model.JourneyStopKind
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.repository.GlobalSearch
import com.soundscape.app.core.domain.repository.GlobalSearchRepository
import com.soundscape.app.core.domain.repository.LocalContentDrafts
import com.soundscape.app.core.domain.repository.MusicJourneys
import com.soundscape.app.core.domain.repository.MusicPins
import com.soundscape.app.core.domain.repository.PlaceCards
import com.soundscape.app.core.domain.repository.PlaylistGenerator
import com.soundscape.app.core.domain.repository.PlaylistReader
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.SearchCategory
import com.soundscape.app.core.domain.repository.SearchFilters
import com.soundscape.app.core.domain.repository.SearchHit
import com.soundscape.app.core.domain.repository.SearchPlaceKind
import com.soundscape.app.core.domain.repository.TrackCatalog
import com.soundscape.app.core.domain.usecase.GeneratePlaylistUseCase
import java.util.UUID
import kotlinx.coroutines.flow.first

class JourneyEditor(
    private val session: ProfileSession,
    private val journeys: MusicJourneys,
    private val places: PlaceCards,
    private val pins: MusicPins,
    private val reader: PlaylistReader,
    internal val catalog: TrackCatalog,
    generator: PlaylistGenerator,
    internal val search: GlobalSearchRepository,
    private val drafts: LocalContentDrafts,
) {
    private val generate = GeneratePlaylistUseCase(session, generator)
    private var lastWrite: Pair<JourneyInput, MutationIdentity>? = null
    private val denied = DomainResult.Failure(DomainError.Unauthenticated)

    private fun active(owner: JourneyOwner) =
        owner.id == session.accountId.value && owner.identity == session.signInIdentity.value

    private fun requireActive(owner: JourneyOwner) {
        if (!active(owner)) throw kotlinx.coroutines.CancellationException("Account changed")
    }

    suspend fun load(owner: JourneyOwner, id: UUID, draft: Boolean): DomainResult<JourneyForm> {
        if (!active(owner)) return denied
        return if (draft) loadDraft(owner, id) else when (val result = journeys.get(id)) {
            is DomainResult.Failure -> result
            is DomainResult.Success -> with(result.value) {
                if (ownerId != owner.id || this.id != id || !active(owner)) denied
                else resolve(owner, JourneyForm(id, revision, savedRoute = route),
                    JourneyInput(title, visibility, stops, playlistId, description))
            }
        }
    }

    private suspend fun loadDraft(owner: JourneyOwner, id: UUID): DomainResult<JourneyForm> {
        val scope = LocalAccountScope.Account(owner.id)
        val row = drafts.observe(scope).first().find { it.id == id && it.scope == scope }
        val input = (row?.input as? LocalContentInput.Journey)?.input
            ?: return DomainResult.Failure(DomainError.NotFound)
        return resolve(owner, JourneyForm(id, row.basedOnServerRevision, draftRevision = row.revision), input)
    }

    private suspend fun resolve(
        owner: JourneyOwner, base: JourneyForm, input: JourneyInput,
    ): DomainResult<JourneyForm> {
        val stops = input.stops.map { stop ->
            requireActive(owner)
            (resolveStop(stop) as? DomainResult.Success)?.value ?: Waypoint(stop, "Место недоступно", null, false)
        }
        requireActive(owner)
        val linked = input.playlistId?.takeIf { input.newTrackIds == null }
        val playlist = linked?.let { (reader.get(it) as? DomainResult.Success)?.value }?.takeIf {
            it.id == linked && (it.ownerId == owner.id || it.visibility == Visibility.PUBLIC)
        }
        val original = playlist?.items.orEmpty().map { it.track }
        val tracks = input.newTrackIds?.let {
            when (val result = tracks(owner, it)) {
                is DomainResult.Failure -> return result
                is DomainResult.Success -> result.value
            }
        } ?: original
        requireActive(owner)
        return DomainResult.Success(base.copy(title = input.title, description = input.description.orEmpty(),
            visibility = input.visibility, stops = stops, playlist = linked, tracks = tracks,
            original = original.map { it.id }, playlistUnavailable = linked != null && playlist == null,
            replacement = input.playlistId?.takeIf { input.newTrackIds != null } ?: base.replacement))
    }

    internal suspend fun resolveStop(stop: JourneyStop): DomainResult<Waypoint> =
        if (stop.kind == JourneyStopKind.PLACE) {
            when (val result = places.getPlace(stop.id)) {
                is DomainResult.Failure -> result
                is DomainResult.Success -> with(result.value) {
                    DomainResult.Success(Waypoint(stop, title, coordinates, true, description))
                }
            }
        } else {
            when (val result = pins.get(stop.id)) {
                is DomainResult.Failure -> result
                is DomainResult.Success -> with(result.value) {
                    DomainResult.Success(Waypoint(stop, title, coordinates,
                        visibility == Visibility.PUBLIC, description))
                }
            }
        }

    suspend fun generate(owner: JourneyOwner, form: JourneyForm): DomainResult<List<Track>> {
        if (!active(owner) || !form.preview.canGenerate || form.stops.any { !it.isPublic }) return denied
        val request = GenerationRequest.Journey(form.stops.map { it.stop }, route = form.preview)
        return when (val result = generate(request)) {
            is DomainResult.Failure -> result
            is DomainResult.Success -> tracks(owner, result.value.items.map { it.trackId })
        }
    }

    private suspend fun tracks(owner: JourneyOwner, ids: List<UUID>): DomainResult<List<Track>> {
        val loaded = ids.map { id ->
            requireActive(owner)
            when (val result = catalog.getTrack(id)) {
                is DomainResult.Failure -> return result
                is DomainResult.Success -> result.value
            }
        }
        return DomainResult.Success(loaded)
    }

    suspend fun local(owner: JourneyOwner, form: JourneyForm): DomainResult<JourneyForm> {
        if (!active(owner)) return denied
        val result = drafts.save(LocalAccountScope.Account(owner.id), form.id, LocalContentInput.Journey(form.input()),
            form.draftRevision, form.revision)
        return when (result) {
            is DomainResult.Failure -> result
            is DomainResult.Success -> DomainResult.Success(form.copy(draftRevision = result.value.revision))
        }
    }

    suspend fun save(owner: JourneyOwner, form: JourneyForm): DomainResult<UUID> {
        if (!active(owner) || !form.valid) return denied
        val input = form.input()
        val key = lastWrite?.takeIf { (previous, mutation) ->
            previous == input && mutation.objectId == form.id && mutation.accountId == owner.id &&
                mutation.expectedRevision == form.revision
        }?.second ?: MutationIdentity(owner.id, form.id, UUID.randomUUID(), form.revision)
        lastWrite = input to key
        return when (val result = journeys.save(key, input)) {
            is DomainResult.Failure -> result
            is DomainResult.Success -> {
                if (!active(owner) || result.value.ownerId != owner.id || result.value.id != form.id) denied
                else {
                    form.draftRevision?.let { drafts.delete(LocalAccountScope.Account(owner.id), form.id, it) }
                    DomainResult.Success(form.id)
                }
            }
        }
    }

    suspend fun delete(owner: JourneyOwner, form: JourneyForm): DomainResult<Unit> {
        if (!active(owner) || form.revision == null) return denied
        return journeys.delete(MutationIdentity(owner.id, form.id, UUID.randomUUID(), form.revision))
    }
}

suspend fun JourneyEditor.find(query: String, music: Boolean): DomainResult<List<SearchHit>> {
    val category = if (music) SearchCategory.TRACK else SearchCategory.PLACE
    val request = GlobalSearch(query.trim(), category, SearchFilters(), includePublicMusicPins = !music)
    return when (val result = search.search(request, 30, 0)) {
        is DomainResult.Failure -> result
        is DomainResult.Success -> DomainResult.Success(result.value.items.filter { it.category == category })
    }
}

suspend fun JourneyEditor.add(form: JourneyForm, hit: SearchHit): DomainResult<JourneyForm> {
    if (hit.category == SearchCategory.TRACK) {
        return when (val result = catalog.getTrack(hit.id)) {
            is DomainResult.Failure -> result
            is DomainResult.Success -> DomainResult.Success(form.copy(tracks = form.tracks + result.value))
        }
    }
    val kind = if (hit.placeKind == SearchPlaceKind.PIN) JourneyStopKind.PIN else JourneyStopKind.PLACE
    return when (val result = resolveStop(JourneyStop(hit.id, kind))) {
        is DomainResult.Failure -> result
        is DomainResult.Success -> DomainResult.Success(form.copy(stops = form.stops + result.value))
    }
}
