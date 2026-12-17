package com.soundscape.app.presentation.map

import androidx.lifecycle.ViewModel
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MapPlace
import com.soundscape.app.core.domain.model.MapPlaceKind
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.MusicPin
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.repository.MusicPins
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.TrackMetadata
import com.soundscape.app.core.domain.repository.TrackMetadataReader
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class MapAccount(val owner: UUID, val identity: UUID)

internal data class MapSession(val owner: UUID?, val identity: UUID?) {
    val account: MapAccount? get() = if (owner != null && identity != null) MapAccount(owner, identity) else null
}

internal data class PinMusic(val tracks: List<TrackMetadata>, val missing: Int = 0)

@HiltViewModel
class MapAccountViewModel @Inject constructor(
    private val session: ProfileSession,
    private val pins: MusicPins,
    private val tracks: TrackMetadataReader,
    private val gallery: com.soundscape.app.core.domain.repository.PhotoGalleryReader? = null,
) : ViewModel() {
    internal val accountId = session.accountId
    internal val signInIdentity = session.signInIdentity

    suspend fun pinPhoto(id: UUID): com.soundscape.app.core.domain.model.MediaImageRequest? {
        val identity = session.signInIdentity.value
        val result = gallery?.read(com.soundscape.app.core.domain.repository.PhotoGalleryType.PIN, id)
        return (result as? DomainResult.Success)?.value?.firstOrNull()
            ?.takeIf { identity == session.signInIdentity.value }
    }

    internal suspend fun load(account: MapAccount): MapPlacesState {
        var offset = 0
        var error: DomainError? = null
        val places = linkedMapOf<UUID, MapPlace>()
        var more = true
        while (more && error == null && offset < MAX_ITEMS) {
            if (!active(account)) return MapPlacesState()
            val result = pins.listMine(PageRequest(PAGE_SIZE, offset))
            currentCoroutineContext().ensureActive()
            when (result) {
                is DomainResult.Failure -> error = result.error
                is DomainResult.Success -> {
                    val page = result.value
                    if (page.items.any { it.ownerId != account.owner }) {
                        places.clear()
                        error = DomainError.Forbidden
                    } else {
                        page.items.forEach { pin ->
                            places[pin.id] = MapPlace(
                                pin.id, MapPlaceKind.PIN, pin.title, pin.coordinates, pin.description,
                            )
                        }
                        more = page.hasMore && page.items.isNotEmpty()
                        offset += page.items.size
                    }
                }
            }
        }
        return if (active(account)) {
            MapPlacesState(
                places = places.values.toList(), error = error, loaded = true, partial = more && offset >= MAX_ITEMS,
            )
        } else MapPlacesState()
    }

    internal suspend fun pinMusic(
        scope: MapSession, id: UUID, own: Boolean, openedPin: MusicPin? = null,
    ): DomainResult<PinMusic> {
        if (!active(scope)) return DomainResult.Failure(DomainError.Unauthenticated)
        val result = openedPin?.let { DomainResult.Success(it) } ?: pins.get(id)
        val music = when (result) {
            is DomainResult.Success -> readPinTracks(scope, id, own, result.value)
            is DomainResult.Failure -> result
        }
        currentCoroutineContext().ensureActive()
        return if (active(scope)) music else DomainResult.Failure(DomainError.Unauthenticated)
    }

    private suspend fun readPinTracks(
        scope: MapSession, id: UUID, own: Boolean, pin: MusicPin,
    ): DomainResult<PinMusic> {
        currentCoroutineContext().ensureActive()
        return when {
            !active(scope) -> DomainResult.Failure(DomainError.Unauthenticated)
            pin.id != id || !pin.isReadable(scope, own) -> DomainResult.Failure(DomainError.NotFound)
            pin.trackIds.isEmpty() -> DomainResult.Success(PinMusic(emptyList()))
            else -> when (val result = tracks.read(pin.trackIds)) {
                is DomainResult.Failure -> result
                is DomainResult.Success -> {
                    val byId = result.value.associateBy(TrackMetadata::id)
                    val ordered = pin.trackIds.mapNotNull(byId::get)
                    DomainResult.Success(PinMusic(ordered, missing = pin.trackIds.size - ordered.size))
                }
            }
        }
    }

    private fun MusicPin.isReadable(scope: MapSession, own: Boolean): Boolean {
        val owned = scope.identity != null && ownerId == scope.owner
        return if (own) owned else visibility == Visibility.PUBLIC
    }

    private fun active(scope: MapSession) =
        accountId.value == scope.owner && signInIdentity.value == scope.identity

    private fun active(account: MapAccount) =
        accountId.value == account.owner && signInIdentity.value == account.identity

    private companion object {
        const val PAGE_SIZE = 100
        const val MAX_ITEMS = 500
    }
}
