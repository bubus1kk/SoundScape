package com.soundscape.app.core.domain.usecase

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MapPlaceKind
import com.soundscape.app.core.domain.model.MusicPlace
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.model.flatMap
import com.soundscape.app.core.domain.repository.MusicPins
import com.soundscape.app.core.domain.repository.MusicPlaceRepository
import java.util.UUID

class GetPublicMusicPinUseCase(private val pins: MusicPins, private val places: MusicPlaceRepository) {
    suspend fun read(id: UUID) = pins.get(id).flatMap { pin ->
        if (pin.id == id && pin.visibility == Visibility.PUBLIC) DomainResult.Success(pin)
        else DomainResult.Failure(DomainError.NotFound)
    }

    suspend operator fun invoke(id: UUID): DomainResult<MusicPlace> = read(id).flatMap { pin ->
        places.getDiscoveryTracks(id, MapPlaceKind.PIN).flatMap { tracks ->
            if (tracks.none { it.validate() is DomainResult.Success }) DomainResult.Failure(DomainError.NotFound)
            else DomainResult.Success(
                MusicPlace(id, pin.title, pin.coordinates, pin.description, kind = MapPlaceKind.PIN),
            )
        }
    }
}
