package com.soundscape.app.core.data

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.EditorialApproval
import com.soundscape.app.core.domain.model.EditorialContent
import com.soundscape.app.core.domain.model.EditorialDraft
import com.soundscape.app.core.domain.model.EditorialFinding
import com.soundscape.app.core.domain.model.EditorialIssue
import com.soundscape.app.core.domain.model.EditorialReadiness
import com.soundscape.app.core.domain.model.EditorialRevision
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.domain.model.MusicPlace
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.repository.EditorialPublication
import com.soundscape.app.core.domain.repository.EditorialRepository
import com.soundscape.app.core.network.EditorialApi
import com.soundscape.app.core.network.EditorialDraftDto
import com.soundscape.app.core.network.EditorialPlaceDto
import com.soundscape.app.core.network.EditorialReadinessDto
import com.soundscape.app.core.network.EditorialRevisionDto
import com.soundscape.app.core.network.SessionCredential
import dagger.Lazy
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import retrofit2.Response

private const val MAX_EDITORIAL_CITIES = 20

/** Editorial preparation and explicit publication, using the backend's role checks. */
@Singleton
class RemoteEditorial @Inject constructor(
    private val api: Lazy<EditorialApi>,
    private val session: SupabaseProfileSession,
    private val remote: RemoteCall,
    private val media: RemoteMediaWriter,
) : EditorialRepository, EditorialPublication {
    override suspend fun cities(page: PageRequest): DomainResult<Page<MusicPlace>> = session.authorized { credential ->
        remote.execute({ api.get().cities(JsonObject(emptyMap()), credential) }) { rows ->
            require(rows.size <= MAX_EDITORIAL_CITIES)
            rows.mapNotNull { row ->
                when (row.binding) {
                    "BOUND" -> requireNotNull(row.placeId).toUuid()
                    "MISSING", "AMBIGUOUS" -> null
                    else -> throw IllegalArgumentException("Invalid editorial binding")
                }
            }.also { require(it.distinct().size == it.size) }
        }.flatMap { ids ->
            val selected = ids.drop(page.offset).take(page.limit)
            val more = ids.size - page.offset > selected.size
            if (selected.isEmpty()) DomainResult.Success(Page(emptyList(), more))
            else remote.execute({ api.get().cityLocations("in.(${selected.joinToString(",")})", credential) }) {
                require(it.type == "FeatureCollection")
                val byId = it.features.associateBy { feature -> feature.properties.id.toUuid() }
                require(byId.keys == selected.toSet() && it.features.size == selected.size)
                Page(selected.map { id -> byId.getValue(id).toMusicPlace(id) }, more)
            }
        }
    }

    override suspend fun draft(placeId: UUID) = session.authorized { credential ->
        remote.execute({ api.get().draft(EditorialPlaceDto(placeId.toString()), credential) }) {
            it.toDomain(placeId)
        }
    }

    override suspend fun save(expected: EditorialRevision, content: EditorialContent) =
        draftAction(expected) { dto, credential ->
            val body = content.toDto(dto)
            api.get().save(body, credential)
        }

    override suspend fun check(expected: EditorialRevision): DomainResult<EditorialReadiness> =
        session.authorized { credential ->
            remote.execute({ api.get().check(EditorialPlaceDto(expected.placeId.toString()), credential) }) {
                it.toDomain()
            }.flatMap {
                if (it.revision == expected.revision) DomainResult.Success(it)
                else DomainResult.Failure(
                    DomainError.RevisionMismatch(expected.revision.toLong(), it.revision.toLong()),
                )
            }
        }

    override suspend fun uploadCover(placeId: UUID, image: MediaReference) = media.uploadEditorialCover(image)

    override suspend fun approve(expected: EditorialRevision) =
        draftAction(expected) { dto, credential -> api.get().approve(dto, credential) }

    override suspend fun publish(expected: EditorialRevision) =
        draftAction(expected) { dto, credential -> api.get().publish(dto, credential) }

    override suspend fun unpublish(expected: EditorialRevision) =
        draftAction(expected) { dto, credential -> api.get().unpublish(dto, credential) }

    private suspend fun draftAction(
        expected: EditorialRevision,
        request: suspend (EditorialRevisionDto, SessionCredential) -> Response<EditorialDraftDto>,
    ): DomainResult<EditorialDraft> = session.authorized { credential ->
        val dto = EditorialRevisionDto(expected.placeId.toString(), expected.revision)
        val result = remote.execute({ request(dto, credential) }) { it.toDomain(expected.placeId) }
        if (result is DomainResult.Failure && result.error == DomainError.VersionConflict) {
            result.copy(error = DomainError.RevisionMismatch(expected.revision.toLong()))
        } else result
    }
}

private fun EditorialContent.toDto(revision: EditorialRevisionDto) = buildJsonObject {
    put("placeId", revision.placeId)
    put("expectedRevision", revision.expectedRevision)
    put("title", title)
    put("description", description)
    put("coverPath", coverPath?.let(::JsonPrimitive) ?: JsonNull)
    putJsonArray("genreIds") { genreIds.forEach { add(JsonPrimitive(it)) } }
    putJsonArray("tagIds") { tagIds.forEach { add(JsonPrimitive(it)) } }
    putJsonArray("trackIds") { trackIds.forEach { add(JsonPrimitive(it.toString())) } }
}

private fun EditorialDraftDto.toDomain(expected: UUID): EditorialDraft {
    require(revision > 0)
    val approval = approvedRevision?.let {
        EditorialApproval(it, requireNotNull(approvedBy).toUuid(), Instant.parse(requireNotNull(approvedAt)))
    }
    require(approval != null || (approvedBy == null && approvedAt == null))
    return EditorialDraft(
        EditorialRevision(placeId.toUuid(expected), revision),
        playlistId?.toUuid(),
        EditorialContent(title, description, coverPath, genreIds, tagIds, trackIds.map { it.toUuid() }),
        approval,
        publishedRevision.takeIf { isPublished },
    )
}

private fun EditorialReadinessDto.toDomain(): EditorialReadiness {
    require(revision > 0 && inAppCount >= 0 && externalOnlyCount >= 0)
    return EditorialReadiness(
        revision,
        issues.map { EditorialFinding(EditorialIssue.valueOf(it.code), it.trackId?.toUuid()) },
        readyForApproval, readyForPublication, approvalValid, inAppCount, externalOnlyCount,
    )
}
