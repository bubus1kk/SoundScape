package com.soundscape.app.core.data

import com.soundscape.app.core.domain.model.DiaryEntry
import com.soundscape.app.core.domain.model.DiaryInput
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.JourneyInput
import com.soundscape.app.core.domain.model.JourneyRoute
import com.soundscape.app.core.domain.model.JourneyRouteStatus
import com.soundscape.app.core.domain.model.JourneyStop
import com.soundscape.app.core.domain.model.JourneyStopKind
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.domain.model.MusicJourney
import com.soundscape.app.core.domain.model.MusicPin
import com.soundscape.app.core.domain.model.MusicPinInput
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.network.DiaryDto
import com.soundscape.app.core.network.JourneyDto
import com.soundscape.app.core.network.JourneyStopDto
import com.soundscape.app.core.network.MusicPinDto
import com.soundscape.app.core.network.OffsetPageDto
import com.soundscape.app.core.network.SaveDiaryDto
import com.soundscape.app.core.network.SaveJourneyDto
import com.soundscape.app.core.network.SavePinDto
import java.time.LocalDate
import java.util.UUID

internal fun <T, R> OffsetPageDto<T>.toDomain(page: PageRequest, item: (T) -> R): Page<R> {
    require(limit == page.limit && offset == page.offset && items.size <= limit)
    return Page(items.map(item), hasMore)
}

internal fun String.toUuid(expected: UUID? = null): UUID =
    UUID.fromString(this).also { require(it.toString().equals(this, true) && (expected == null || it == expected)) }

internal fun DiaryInput.toDto(id: UUID, visibility: String?, revision: Long?, mutation: MutationIdentity?) =
    SaveDiaryDto(
        id.toString(), title, date.toString(), trackIds.map(UUID::toString), photos.map(MediaReference::value),
        visibility, coordinates?.latitude, coordinates?.longitude, locationName, musicPinId?.toString(), body,
        mutation?.idempotencyKey?.toString(), revision,
    )

internal fun MusicPinInput.toDto(id: UUID, mutation: MutationIdentity?) = SavePinDto(
    id.toString(), title, coordinates.latitude, coordinates.longitude, visibility.name,
    trackIds.map(UUID::toString), photos.map(MediaReference::value), description, visitDate?.toString(),
    mutation?.idempotencyKey?.toString(), mutation?.expectedRevision,
)

internal fun JourneyInput.toDto(id: UUID, mutation: MutationIdentity?) = SaveJourneyDto(
    id.toString(), title, visibility.name,
    stops.mapIndexed { index, stop -> JourneyStopDto(stop.kind.name, stop.id.toString(), index + 1) },
    playlistId?.toString(), mutation?.idempotencyKey?.toString(), mutation?.expectedRevision,
    description, newTrackIds?.map(UUID::toString),
)

internal fun MusicPinDto.toDomain(expected: UUID? = null) = MusicPin(
    id.toUuid(expected), ownerId.toUuid(), title, requiredPoint(latitude, longitude), trackIds.map { it.toUuid() },
    photoPaths.map(::MediaReference), Visibility.valueOf(visibility), revision, description,
    visitDate?.let(LocalDate::parse),
).also { require(it.validate() is DomainResult.Success) }

internal fun DiaryDto.toDomain(expected: UUID? = null, useMapPoint: Boolean = false): DiaryEntry {
    val original = point(latitude, longitude)
    val coordinates = if (useMapPoint) point(mapLatitude, mapLongitude) ?: original else original
    return DiaryEntry(
        id.toUuid(expected), ownerId.toUuid(), title, LocalDate.parse(eventDate), trackIds.map { it.toUuid() },
        photoPaths.map(::MediaReference), revision, Visibility.valueOf(visibility), locationName,
        coordinates, musicPinId?.toUuid(), body,
    ).also { require(it.validate() is DomainResult.Success) }
}

private fun point(lat: Double?, lon: Double?): GeoPoint? {
    require((lat == null) == (lon == null))
    return lat?.let { requiredPoint(it, requireNotNull(lon)) }
}

internal fun JourneyDto.toDomain(expected: UUID? = null): MusicJourney {
    val ordered = stops.sortedBy { it.position }
    require(ordered.map { it.position } == (1..ordered.size).toList())
    val status = JourneyRouteStatus.valueOf(routeStatus)
    require(!canGenerate || status == JourneyRouteStatus.READY)
    return MusicJourney(
        id.toUuid(expected), ownerId.toUuid(), title, Visibility.valueOf(visibility),
        ordered.map { JourneyStop(it.id.toUuid(), JourneyStopKind.valueOf(it.kind)) },
        revision, playlistId?.toUuid(),
        JourneyRoute.fromMilliseconds(durationMs, inAppDurationMs, status, canGenerate), description,
    ).also { require(it.validate() is DomainResult.Success) }
}

internal fun requiredPoint(lat: Double, lon: Double): GeoPoint =
    requireNotNull((GeoPoint.create(lat, lon) as? DomainResult.Success)?.value)
