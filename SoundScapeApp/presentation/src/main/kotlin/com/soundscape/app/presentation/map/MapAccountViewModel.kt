package com.soundscape.app.presentation.map

import androidx.lifecycle.ViewModel
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MapPlace
import com.soundscape.app.core.domain.model.MapPlaceKind
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.repository.MusicPins
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.TrackCatalog
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class MapAccount(val owner: UUID, val identity: UUID)

@HiltViewModel
class MapAccountViewModel @Inject constructor(
    private val session: ProfileSession,
    private val pins: MusicPins,
    private val tracks: TrackCatalog,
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

    internal suspend fun track(account: MapAccount, id: UUID): Track? {
        if (!active(account)) return null
        val pin = (pins.get(id) as? DomainResult.Success)?.value
        val trackId = pin?.takeIf { it.id == id && it.ownerId == account.owner }?.trackIds?.firstOrNull()
        val track = if (trackId != null && active(account)) {
            (tracks.getTrack(trackId) as? DomainResult.Success)?.value
        } else null
        currentCoroutineContext().ensureActive()
        return track.takeIf { active(account) }
    }

    private fun active(account: MapAccount) =
        accountId.value == account.owner && signInIdentity.value == account.identity

    private companion object {
        const val PAGE_SIZE = 100
        const val MAX_ITEMS = 500
    }
}
