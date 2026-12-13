package com.soundscape.app.core.data.offline

import com.soundscape.app.core.data.RemoteCall
import com.soundscape.app.core.data.flatMap
import com.soundscape.app.core.data.SupabaseProfileSession
import com.soundscape.app.core.data.toDto
import com.soundscape.app.core.data.toSaveDto
import com.soundscape.app.core.data.toUuid
import com.soundscape.app.core.data.writeContent
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.OfflineEdit
import com.soundscape.app.core.domain.model.ShareKind
import com.soundscape.app.core.domain.model.SyncOperation
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.data.map
import com.soundscape.app.core.domain.usecase.validateForSync
import com.soundscape.app.core.network.DeleteContentDto
import com.soundscape.app.core.network.DiaryApi
import com.soundscape.app.core.network.GetPlaylistRequestDto
import com.soundscape.app.core.network.JourneyApi
import com.soundscape.app.core.network.ObjectIdDto
import com.soundscape.app.core.network.PinApi
import com.soundscape.app.core.network.PlaylistsApi
import com.soundscape.app.core.network.PreparedMutationApi
import com.soundscape.app.core.network.SessionCredential
import java.util.UUID
import javax.inject.Inject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import retrofit2.Retrofit

/** Uses the normal authorized content RPCs with the exact JSON retained by the outbox. */
internal class PreparedContentMutations @Inject constructor(
    retrofit: Retrofit,
    private val session: SupabaseProfileSession,
    private val remote: RemoteCall,
    private val json: Json,
    private val metadata: OfflineMetadata,
) {
    private val mutation = retrofit.create(PreparedMutationApi::class.java)
    private val diary = retrofit.create(DiaryApi::class.java)
    private val pins = retrofit.create(PinApi::class.java)
    private val journeys = retrofit.create(JourneyApi::class.java)
    private val playlists = retrofit.create(PlaylistsApi::class.java)

    suspend fun prepare(operation: SyncOperation): DomainResult<String> = operation.edit.validateForSync().flatMap {
        val identity = operation.identity
        val id = identity.objectId
        when (val edit = operation.edit) {
            is OfflineEdit.Playlist -> DomainResult.Success(json.encodeToString(
                edit.input.toSaveDto(id, identity.expectedRevision)
                    .copy(idempotencyKey = identity.idempotencyKey.toString()),
            ))
            is OfflineEdit.Pin -> DomainResult.Success(json.encodeToString(edit.input.toDto(id, identity)))
            is OfflineEdit.Journey -> DomainResult.Success(json.encodeToString(edit.input.toDto(id, identity)))
            is OfflineEdit.Delete -> DomainResult.Success(json.encodeToString(DeleteContentDto(id.toString(),
                checkNotNull(identity.expectedRevision), identity.idempotencyKey.toString())))
            is OfflineEdit.Diary -> prepareDiary(operation, edit)
        }
    }

    private suspend fun prepareDiary(operation: SyncOperation, edit: OfflineEdit.Diary): DomainResult<String> {
        val identity = operation.identity
        val revision = identity.expectedRevision
        val selected = edit.input.visibility?.name ?: if (revision == null) Visibility.PRIVATE.name else null
        val visibility = if (selected != null) DomainResult.Success(selected)
        else session.authorized(identity.accountId) { credential ->
            remote.execute({ diary.diaryEntry(ObjectIdDto(identity.objectId.toString()), credential) }) {
                require(it.ownerId.toUuid() == identity.accountId && it.id.toUuid() == identity.objectId)
                Visibility.valueOf(it.visibility).name
            }
        }
        return visibility.map { json.encodeToString(edit.input.toDto(identity.objectId, it, revision, identity)) }
    }

    suspend fun send(operation: SyncOperation, prepared: String): DomainResult<Long?> {
        val kind = operation.edit.kind()
        val deleting = operation.edit is OfflineEdit.Delete
        val path = "rest/v1/rpc/${if (deleting) "delete" else "save"}_${kind.rpcSuffix()}"
        val payload = json.parseToJsonElement(prepared).jsonObject
        return session.writeContent(operation.identity) { credential ->
            remote.execute({ mutation.send(path, payload, credential) }) {
                require(it["id"]?.jsonPrimitive?.content?.toUuid() == operation.identity.objectId)
                if (deleting) {
                    require(it["success"]?.jsonPrimitive?.booleanOrNull == true)
                    null
                }
                else {
                    require(it["ownerId"]?.jsonPrimitive?.content?.toUuid() == operation.accountId)
                    val revision = it["revision"]?.jsonPrimitive?.longOrNull
                    require(revision != null && revision > 0)
                    if (kind == ShareKind.MUSIC_PIN) {
                        require(revision == (operation.identity.expectedRevision ?: 0L) + 1)
                    }
                    revision
                }
            }
        }.invalidateOnSuccess(metadata, kind.name)
    }

    suspend fun serverVersion(operation: SyncOperation): DomainResult<RemoteConflictVersion> =
        session.authorized(operation.accountId) { credential ->
            readVersion(operation, credential)
        }

    private suspend fun readVersion(operation: SyncOperation, credential: SessionCredential):
        DomainResult<RemoteConflictVersion> {
        val id = operation.identity.objectId.toString()
        val request = ObjectIdDto(id)
        return when (operation.edit.kind()) {
            ShareKind.PLAYLIST -> remote.execute({ playlists.get(GetPlaylistRequestDto(id), credential) }) {
                val safe = it.copy(coverPath = it.coverPath?.takeIf(::safeLocalPath))
                version(operation, it.id, it.ownerId, it.revision, json.encodeToString(safe))
            }
            ShareKind.MUSIC_PIN -> remote.execute({ pins.pin(request, credential) }) {
                val safe = it.copy(photoPaths = it.photoPaths.filter(::safeLocalPath))
                version(operation, it.id, it.ownerId, it.revision, json.encodeToString(safe))
            }
            ShareKind.TRAVEL_EVENT -> remote.execute({ diary.diaryEntry(request, credential) }) {
                val safe = it.copy(photoPaths = it.photoPaths.filter(::safeLocalPath))
                version(operation, it.id, it.ownerId, it.revision, json.encodeToString(safe))
            }
            ShareKind.JOURNEY -> remote.execute({ journeys.journey(request, credential) }) {
                version(operation, it.id, it.ownerId, it.revision, json.encodeToString(it))
            }
            ShareKind.PROFILE -> invalidOperation()
        }
    }

    private fun version(operation: SyncOperation, id: String, owner: String, revision: Long, payload: String):
        RemoteConflictVersion {
        require(UUID.fromString(id) == operation.identity.objectId && UUID.fromString(owner) == operation.accountId)
        require(revision > 0)
        return RemoteConflictVersion(revision, payload)
    }
}

internal fun OfflineEdit.kind(): ShareKind = when (this) {
    is OfflineEdit.Playlist -> ShareKind.PLAYLIST
    is OfflineEdit.Pin -> ShareKind.MUSIC_PIN
    is OfflineEdit.Diary -> ShareKind.TRAVEL_EVENT
    is OfflineEdit.Journey -> ShareKind.JOURNEY
    is OfflineEdit.Delete -> kind
}

private fun ShareKind.rpcSuffix(): String = when (this) {
    ShareKind.PLAYLIST -> "playlist"
    ShareKind.MUSIC_PIN -> "music_pin"
    ShareKind.TRAVEL_EVENT -> "travel_event"
    ShareKind.JOURNEY -> "music_journey"
    ShareKind.PROFILE -> error("Unsupported mutation")
}
