package com.soundscape.app.core.data

import com.soundscape.app.core.domain.model.DiaryEntry
import com.soundscape.app.core.domain.model.DiaryInput
import com.soundscape.app.core.domain.model.DiaryQuery
import com.soundscape.app.core.domain.model.DomainError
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
import com.soundscape.app.core.domain.repository.ContentScope
import com.soundscape.app.core.domain.repository.MusicDiary
import com.soundscape.app.core.domain.repository.MusicJourneys
import com.soundscape.app.core.domain.repository.MusicPins
import com.soundscape.app.core.network.ContentActionDto
import com.soundscape.app.core.network.DiaryApi
import com.soundscape.app.core.network.JourneyApi
import com.soundscape.app.core.network.PinApi
import com.soundscape.app.core.network.DeleteContentDto
import com.soundscape.app.core.network.DiaryDto
import com.soundscape.app.core.network.JourneyDto
import com.soundscape.app.core.network.JourneyStopDto
import com.soundscape.app.core.network.ListDiaryDto
import com.soundscape.app.core.network.MusicPinDto
import com.soundscape.app.core.network.ObjectIdDto
import com.soundscape.app.core.network.OffsetDto
import com.soundscape.app.core.network.OffsetPageDto
import com.soundscape.app.core.network.SaveDiaryDto
import com.soundscape.app.core.network.SaveJourneyDto
import com.soundscape.app.core.network.SavePinDto
import com.soundscape.app.core.network.ScopedOffsetDto
import com.soundscape.app.core.network.SessionCredential
import dagger.Lazy
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import retrofit2.Response

/** Music pin reads and revisioned writes using the caller's backend permissions. */
@Singleton
class RemoteMusicPins @Inject constructor(
    private val api: Lazy<PinApi>,
    private val session: SupabaseProfileSession,
    private val remote: RemoteCall,
) : MusicPins {
    override suspend fun get(id: UUID) = session.optional { credential ->
        remote.execute({ api.get().pin(ObjectIdDto(id.toString()), credential) }) { it.toDomain(id) }
    }

    override suspend fun listMine(page: PageRequest) = session.authorized { credential ->
        remote.execute({ api.get().pins(OffsetDto(page.limit, page.offset), credential) }) {
            it.toDomain(page) { item -> item.toDomain() }
        }
    }

    override suspend fun create(id: UUID, input: MusicPinInput) = save(id, input, null)

    override suspend fun save(mutation: MutationIdentity, input: MusicPinInput) =
        save(mutation.objectId, input, mutation)

    private suspend fun save(id: UUID, input: MusicPinInput, mutation: MutationIdentity?): DomainResult<MusicPin> {
        val dto = SavePinDto(
            id = id.toString(),
            title = input.title,
            latitude = input.coordinates.latitude,
            longitude = input.coordinates.longitude,
            visibility = input.visibility.name,
            trackIds = input.trackIds.map(UUID::toString),
            photoPaths = input.photos.map(MediaReference::value),
            description = input.description,
            visitDate = input.visitDate?.toString(),
            idempotencyKey = mutation?.idempotencyKey?.toString(),
            expectedRevision = mutation?.expectedRevision,
        )
        return session.writeContent(mutation) { credential ->
            remote.execute({ api.get().savePin(dto, credential) }) { it.toDomain(id) }
        }
    }

    override suspend fun delete(mutation: MutationIdentity) =
        session.delete(remote, mutation) { dto, credential -> api.get().deletePin(dto, credential) }
}

/** Diary reads, server-backed map filters and revisioned writes. */
@Singleton
class RemoteMusicDiary @Inject constructor(
    private val api: Lazy<DiaryApi>,
    private val session: SupabaseProfileSession,
    private val remote: RemoteCall,
) : MusicDiary {
    override suspend fun get(id: UUID) = session.optional { credential -> read(id, credential) }

    private suspend fun read(id: UUID, credential: SessionCredential) =
        remote.execute({ api.get().diaryEntry(ObjectIdDto(id.toString()), credential) }) { it.toDomain(id) }

    override suspend fun list(query: DiaryQuery): DomainResult<Page<DiaryEntry>> {
        val dto = ListDiaryDto(
            query.page.limit, query.page.offset, query.from?.toString(), query.until?.toString(),
            query.locationQuery, query.mapOnly,
        )
        return session.authorized { credential ->
            remote.execute({ api.get().diary(dto, credential) }) {
                it.toDomain(query.page) { item -> item.toDomain(useMapPoint = true) }
            }
        }
    }

    override suspend fun create(id: UUID, input: DiaryInput) = save(id, input, null, null)

    override suspend fun update(id: UUID, expectedRevision: Long, input: DiaryInput) =
        save(id, input, expectedRevision, null)

    override suspend fun save(mutation: MutationIdentity, input: DiaryInput) =
        save(mutation.objectId, input, mutation.expectedRevision, mutation)

    private suspend fun save(
        id: UUID, input: DiaryInput, revision: Long?, mutation: MutationIdentity?,
    ): DomainResult<DiaryEntry> {
        var wire: SaveDiaryDto? = null
        return session.writeContent(mutation) { credential ->
            val visibility = when {
                wire != null -> DomainResult.Success(wire?.visibility)
                input.visibility != null || revision == null -> DomainResult.Success(input.visibility?.name)
                else -> read(id, credential).map { it.visibility.name }
            }
            visibility.flatMap { selected ->
                val dto = wire ?: input.toDto(id, selected, revision, mutation).also { wire = it }
                remote.execute({ api.get().saveDiary(dto, credential) }) { it.toDomain(id) }
            }
        }
    }

    override suspend fun delete(mutation: MutationIdentity) =
        session.delete(remote, mutation) { dto, credential -> api.get().deleteDiary(dto, credential) }
}

/** Journeys with server-resolved stop order, status and playback durations. */
@Singleton
class RemoteMusicJourneys @Inject constructor(
    private val api: Lazy<JourneyApi>,
    private val session: SupabaseProfileSession,
    private val remote: RemoteCall,
) : MusicJourneys {
    override suspend fun get(id: UUID) = session.optional { credential ->
        remote.execute({ api.get().journey(ObjectIdDto(id.toString()), credential) }) { it.toDomain(id) }
    }

    override suspend fun list(scope: ContentScope, page: PageRequest): DomainResult<Page<MusicJourney>> {
        val dto = ScopedOffsetDto(scope.name, page.limit, page.offset)
        val request: suspend (SessionCredential) -> DomainResult<Page<MusicJourney>> = { credential ->
            remote.execute({ api.get().journeys(dto, credential) }) {
                it.toDomain(page) { item -> item.toDomain() }
            }
        }
        return if (scope == ContentScope.MINE) session.authorized(request = request) else session.optional(request)
    }

    override suspend fun create(id: UUID, input: JourneyInput) = save(id, input, null)

    override suspend fun save(mutation: MutationIdentity, input: JourneyInput) =
        save(mutation.objectId, input, mutation)

    private suspend fun save(
        id: UUID, input: JourneyInput, mutation: MutationIdentity?,
    ): DomainResult<MusicJourney> {
        val dto = SaveJourneyDto(
            id.toString(), input.title, input.visibility.name,
            input.stops.mapIndexed { index, stop -> JourneyStopDto(stop.kind.name, stop.id.toString(), index + 1) },
            input.playlistId?.toString(), mutation?.idempotencyKey?.toString(), mutation?.expectedRevision,
        )
        return session.writeContent(mutation) { credential ->
            remote.execute({ api.get().saveJourney(dto, credential) }) { it.toDomain(id) }
        }
    }

    override suspend fun delete(mutation: MutationIdentity) =
        session.delete(remote, mutation) { dto, credential -> api.get().deleteJourney(dto, credential) }
}

internal suspend fun <T> SupabaseProfileSession.writeContent(
    mutation: MutationIdentity?, request: suspend (SessionCredential) -> DomainResult<T>,
): DomainResult<T> = authorized(
    mutation?.accountId, retryTransport = mutation != null, request = request,
).let { result ->
    if (result is DomainResult.Failure && mutation != null) when (result.error) {
        DomainError.VersionConflict -> result.copy(error = DomainError.RevisionMismatch(mutation.expectedRevision))
        is DomainError.IdempotencyConflict ->
            result.copy(error = DomainError.IdempotencyConflict(mutation.idempotencyKey))
        else -> result
    } else result
}

internal suspend fun SupabaseProfileSession.delete(
    remote: RemoteCall,
    mutation: MutationIdentity,
    request: suspend (DeleteContentDto, SessionCredential) -> Response<ContentActionDto>,
): DomainResult<Unit> {
    val revision = mutation.expectedRevision
        ?: return DomainResult.Failure(DomainError.Validation("expectedRevision", "required"))
    val dto = DeleteContentDto(mutation.objectId.toString(), revision, mutation.idempotencyKey.toString())
    return writeContent(mutation) { credential ->
        remote.execute({ request(dto, credential) }) { require(it.success && it.id.toUuid() == mutation.objectId) }
    }
}

internal fun <T, R> OffsetPageDto<T>.toDomain(page: PageRequest, item: (T) -> R): Page<R> {
    require(limit == page.limit && offset == page.offset && items.size <= limit)
    return Page(items.map(item), hasMore)
}

internal fun String.toUuid(expected: UUID? = null): UUID =
    UUID.fromString(this).also { require(it.toString().equals(this, true) && (expected == null || it == expected)) }

private fun DiaryInput.toDto(id: UUID, visibility: String?, revision: Long?, mutation: MutationIdentity?) =
    SaveDiaryDto(
        id.toString(), title, date.toString(), trackIds.map(UUID::toString), photos.map(MediaReference::value),
        visibility, coordinates?.latitude, coordinates?.longitude, locationName, musicPinId?.toString(), body,
        mutation?.idempotencyKey?.toString(), revision,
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
        JourneyRoute.fromMilliseconds(durationMs, inAppDurationMs, status, canGenerate),
    ).also { require(it.validate() is DomainResult.Success) }
}

internal fun requiredPoint(lat: Double, lon: Double): GeoPoint =
    requireNotNull((GeoPoint.create(lat, lon) as? DomainResult.Success)?.value)
