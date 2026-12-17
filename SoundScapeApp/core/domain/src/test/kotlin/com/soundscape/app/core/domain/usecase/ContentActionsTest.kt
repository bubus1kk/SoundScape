package com.soundscape.app.core.domain.usecase

import com.soundscape.app.core.domain.model.*
import com.soundscape.app.core.domain.repository.*
import com.soundscape.app.core.domain.model.LocalContentInput
import java.util.UUID
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ContentActionsTest {
    private val pins = object : MusicPins, MusicPinRepository by FakePins() {
        var pinResult: DomainResult<MusicPin> = DomainResult.Failure(DomainError.NotFound)
        override suspend fun get(id: UUID) = pinResult
        override suspend fun listMine(page: PageRequest) = emptyPage<MusicPin>()
        override suspend fun save(mutation: MutationIdentity, input: MusicPinInput) = error("Unexpected pin save")
        override suspend fun delete(mutation: MutationIdentity) = error("Unexpected pin deletion")
    }
    @Test fun `draft validation requires coordinates location and tracks before publication`() {
        assertValidation(LocalContentInput.Pin(title = "Pin", trackIds = listOf(id)).validatedInput())
        assertValidation(validatePin(pinInput().copy(trackIds = emptyList())))
        assertValidation(validateDiary(diaryInput().copy(locationName = null)))
        assertValidation(validateDiary(diaryInput().copy(trackIds = emptyList())))
        assertSuccess(validateDiary(diaryInput()))
    }

    @Test fun `geofence accepts only a public pin with a supported recording`() = runTest {
        val places = FakePlaces()
        val useCase = GetPublicMusicPinUseCase(pins, places)
        val public = MusicPin(id, profile.id, "Public pin", point, listOf(id), emptyList(), Visibility.PUBLIC, 1)
        for (visibility in listOf(Visibility.PRIVATE, Visibility.UNLISTED)) {
            pins.pinResult = DomainResult.Success(public.copy(visibility = visibility))
            assertEquals(DomainResult.Failure(DomainError.NotFound), useCase.read(id))
            assertEquals(DomainResult.Failure(DomainError.NotFound), useCase(id))
        }
        assertEquals(0, places.linkedCalls)

        pins.pinResult = DomainResult.Success(public)
        places.linked = DomainResult.Failure(DomainError.SourceUnavailable())
        assertEquals(DomainResult.Success(public), useCase.read(id))
        assertEquals(0, places.linkedCalls)
        places.linked = DomainResult.Success(emptyList())
        assertEquals(DomainResult.Failure(DomainError.NotFound), useCase(id))
        places.linked = DomainResult.Success(listOf(track()))
        val accepted = useCase(id) as DomainResult.Success
        assertEquals(MapPlaceKind.PIN, accepted.value.kind)
        assertEquals(id to MapPlaceKind.PIN, places.linkedTarget)
        assertEquals(point, accepted.value.coordinates)
    }

    @Test fun `map card follows its kind and published playlist link`() = runTest {
        val reader = FakePlaylists()
        val city = MapPlace(id, MapPlaceKind.CITY, "City", point, playlistId = id)
        val load = LoadPlaceCardUseCase(reader, pins)
        assertEquals(DomainResult.Success(PlaceCard.City(city, playlist())), load(city))
        val withoutPlaylist = city.copy(playlistId = null)
        assertEquals(DomainResult.Success(PlaceCard.City(withoutPlaylist, null)), load(withoutPlaylist))
        reader.existing = DomainResult.Failure(DomainError.NotFound)
        assertEquals(DomainResult.Success(PlaceCard.City(city, null)), load(city))
        reader.existing = DomainResult.Failure(DomainError.Network)
        assertError(load(city), DomainError.Network)
        val pinCard = city.copy(kind = MapPlaceKind.PIN)
        assertError(load(pinCard), DomainError.NotFound)
        val pin = MusicPin(id, profile.id, "Pin", point, listOf(otherId), emptyList(), Visibility.PUBLIC, 1)
        pins.pinResult = DomainResult.Success(pin)
        assertEquals(DomainResult.Success(PlaceCard.Pin(pin)), load(pinCard))
    }

    private fun <T> emptyPage(): DomainResult<Page<T>> = DomainResult.Success(Page(emptyList(), false))
}
