package com.soundscape.app.core.data

import com.soundscape.app.core.data.offline.OfflineMetadata
import com.soundscape.app.core.data.offline.canRetain
import com.soundscape.app.core.data.offline.invalidateOnSuccess
import com.soundscape.app.core.data.offline.retainedRead
import com.soundscape.app.core.data.offline.safeLocalPath
import com.soundscape.app.core.domain.model.DiaryEntry
import com.soundscape.app.core.domain.model.DiaryInput
import com.soundscape.app.core.domain.model.DiaryQuery
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.JourneyInput
import com.soundscape.app.core.domain.model.MusicJourney
import com.soundscape.app.core.domain.model.MusicPin
import com.soundscape.app.core.domain.model.MusicPinInput
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PageRequest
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
import com.soundscape.app.core.network.ListDiaryDto
import com.soundscape.app.core.network.MusicPinDto
import com.soundscape.app.core.network.ObjectIdDto
import com.soundscape.app.core.network.OffsetDto
import com.soundscape.app.core.network.OffsetPageDto
import com.soundscape.app.core.network.ScopedOffsetDto
import com.soundscape.app.core.network.SaveDiaryDto
import com.soundscape.app.core.network.SessionCredential
import dagger.Lazy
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
    private val metadata: OfflineMetadata? = null,
) : MusicPins {
    override suspend fun get(id: UUID) = metadata.retainedRead("MUSIC_PIN", "id/$id", MusicPinDto.serializer(),
        { record, owner -> record.retained(owner) }) {
        session.optional { credential ->
            remote.execute({ api.get().pin(ObjectIdDto(id.toString()), credential) }) { it.toDomain(id); it }
        }
    }.map { it.toDomain(id) }

    override suspend fun listMine(page: PageRequest) = metadata.retainedRead("MUSIC_PIN", "mine/$page",
        OffsetPageDto.serializer(MusicPinDto.serializer()), { value, owner ->
            value.retained { it.retained(owner) }
        }) {
        session.authorized { credential ->
            remote.execute({ api.get().pins(OffsetDto(page.limit, page.offset), credential) }) {
                it.toDomain(page) { item -> item.toDomain() }
                it
            }
        }
    }.map { it.toDomain(page) { item -> item.toDomain() } }

    override suspend fun create(id: UUID, input: MusicPinInput) = save(id, input, null)

    override suspend fun save(mutation: MutationIdentity, input: MusicPinInput) =
        save(mutation.objectId, input, mutation)

    private suspend fun save(id: UUID, input: MusicPinInput, mutation: MutationIdentity?): DomainResult<MusicPin> {
        val dto = input.toDto(id, mutation)
        return session.writeContent(mutation) { credential ->
            remote.execute({ api.get().savePin(dto, credential) }) { it.toDomain(id) }
        }.invalidateOnSuccess(metadata, "MUSIC_PIN")
    }

    override suspend fun delete(mutation: MutationIdentity) =
        session.delete(remote, mutation) { dto, credential -> api.get().deletePin(dto, credential) }
            .invalidateOnSuccess(metadata, "MUSIC_PIN")
}

/** Diary reads, server-backed map filters and revisioned writes. */
@Singleton
class RemoteMusicDiary @Inject constructor(
    private val api: Lazy<DiaryApi>,
    private val session: SupabaseProfileSession,
    private val remote: RemoteCall,
    private val metadata: OfflineMetadata? = null,
) : MusicDiary {
    override suspend fun get(id: UUID) = metadata.retainedRead("TRAVEL_EVENT", "id/$id", DiaryDto.serializer(),
        { record, owner -> record.retained(owner) }) {
        session.optional { credential ->
            remote.execute({ api.get().diaryEntry(ObjectIdDto(id.toString()), credential) }) { it.toDomain(id); it }
        }
    }.map { it.toDomain(id) }

    private suspend fun read(id: UUID, credential: SessionCredential) =
        remote.execute({ api.get().diaryEntry(ObjectIdDto(id.toString()), credential) }) { it.toDomain(id) }

    override suspend fun list(query: DiaryQuery): DomainResult<Page<DiaryEntry>> {
        val dto = ListDiaryDto(
            query.page.limit, query.page.offset, query.from?.toString(), query.until?.toString(),
            query.locationQuery, query.mapOnly,
        )
        return metadata.retainedRead("TRAVEL_EVENT", "mine/$dto", OffsetPageDto.serializer(DiaryDto.serializer()),
            { value, owner -> value.retained { it.retained(owner) } }) {
            session.authorized { credential ->
                remote.execute({ api.get().diary(dto, credential) }) {
                    it.toDomain(query.page) { item -> item.toDomain(useMapPoint = true) }
                    it
                }
            }
        }.map { it.toDomain(query.page) { item -> item.toDomain(useMapPoint = true) } }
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
        }.invalidateOnSuccess(metadata, "TRAVEL_EVENT")
    }

    override suspend fun delete(mutation: MutationIdentity) =
        session.delete(remote, mutation) { dto, credential -> api.get().deleteDiary(dto, credential) }
            .invalidateOnSuccess(metadata, "TRAVEL_EVENT")
}

/** Journeys with server-resolved stop order, status and playback durations. */
@Singleton
class RemoteMusicJourneys @Inject constructor(
    private val api: Lazy<JourneyApi>,
    private val session: SupabaseProfileSession,
    private val remote: RemoteCall,
    private val metadata: OfflineMetadata? = null,
) : MusicJourneys {
    override suspend fun get(id: UUID) = metadata.retainedRead("JOURNEY", "id/$id", JourneyDto.serializer(),
        { record, owner -> record.takeIf { canRetain(it.ownerId, it.visibility, owner) } }) {
        session.optional { credential ->
            remote.execute({ api.get().journey(ObjectIdDto(id.toString()), credential) }) { it.toDomain(id); it }
        }
    }.map { it.toDomain(id) }

    override suspend fun list(scope: ContentScope, page: PageRequest): DomainResult<Page<MusicJourney>> {
        val dto = ScopedOffsetDto(scope.name, page.limit, page.offset)
        val request: suspend (SessionCredential) -> DomainResult<OffsetPageDto<JourneyDto>> = { credential ->
            remote.execute({ api.get().journeys(dto, credential) }) {
                it.toDomain(page) { item -> item.toDomain() }
                it
            }
        }
        return metadata.retainedRead("JOURNEY", "list/$scope/$page", OffsetPageDto.serializer(JourneyDto.serializer()),
            { value, owner -> value.retained { it.takeIf { row -> canRetain(row.ownerId, row.visibility, owner) } } }) {
            if (scope == ContentScope.MINE) session.authorized(request = request) else session.optional(request)
        }.map { it.toDomain(page) { item -> item.toDomain() } }
    }

    override suspend fun create(id: UUID, input: JourneyInput) = save(id, input, null)

    override suspend fun save(mutation: MutationIdentity, input: JourneyInput) =
        save(mutation.objectId, input, mutation)

    private suspend fun save(
        id: UUID, input: JourneyInput, mutation: MutationIdentity?,
    ): DomainResult<MusicJourney> {
        val dto = input.toDto(id, mutation)
        return session.writeContent(mutation) { credential ->
            remote.execute({ api.get().saveJourney(dto, credential) }) { it.toDomain(id) }
        }.invalidateOnSuccess(metadata, "JOURNEY")
    }

    override suspend fun delete(mutation: MutationIdentity) =
        session.delete(remote, mutation) { dto, credential -> api.get().deleteJourney(dto, credential) }
            .invalidateOnSuccess(metadata, "JOURNEY")
}

private fun MusicPinDto.retained(owner: UUID?) = takeIf { canRetain(ownerId, visibility, owner) }
    ?.copy(photoPaths = photoPaths.filter(::safeLocalPath))

private fun DiaryDto.retained(owner: UUID?) = takeIf { canRetain(ownerId, visibility, owner) }
    ?.copy(photoPaths = photoPaths.filter(::safeLocalPath))

private inline fun <T : Any> OffsetPageDto<T>.retained(select: (T) -> T?): OffsetPageDto<T>? {
    val accepted = items.mapNotNull(select)
    return copy(items = accepted).takeIf { accepted.size == items.size }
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
