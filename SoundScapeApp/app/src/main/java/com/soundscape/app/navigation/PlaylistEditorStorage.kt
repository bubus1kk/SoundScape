package com.soundscape.app.navigation

import android.content.Context
import android.graphics.Bitmap
import android.util.AtomicFile
import com.soundscape.app.core.data.RemoteMediaWriter
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.LocalContentDraft
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.repository.LocalContentDrafts
import com.soundscape.app.core.domain.repository.PlaylistLibrary
import com.soundscape.app.core.domain.repository.TrackMetadataReader
import com.soundscape.app.presentation.editor.EditorTrack
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class PlaylistEditorStorage @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val drafts: LocalContentDrafts,
    private val library: PlaylistLibrary,
    private val media: RemoteMediaWriter,
    private val tracks: TrackMetadataReader,
) {
    fun cover(account: UUID, id: UUID) =
        File(context.noBackupFilesDir, "playlist-editor/$account/$id.jpg")

    suspend fun stage(account: UUID, id: UUID, bitmap: Bitmap): Boolean = withContext(Dispatchers.IO) {
        val target = cover(account, id)
        val atomic = AtomicFile(target)
        try {
            target.parentFile?.mkdirs()
            val stream = atomic.startWrite()
            try {
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)) throw IOException("encode")
                atomic.finishWrite(stream)
                true
            } catch (_: IOException) {
                atomic.failWrite(stream)
                false
            }
        } catch (_: IOException) {
            false
        }
    }

    suspend fun upload(account: UUID, id: UUID): DomainResult<String> {
        val bytes = withContext(Dispatchers.IO) {
            runCatching { AtomicFile(cover(account, id)).readFully() }.getOrNull()
        }
            ?: return DomainResult.Failure(DomainError.NotFound)
        val attachment = UUID.nameUUIDFromBytes(id.toString().encodeToByteArray() + bytes)
        return media.uploadDraftPhoto(account, attachment, bytes)
    }

    suspend fun clearCover(account: UUID, id: UUID) = withContext(Dispatchers.IO) {
        AtomicFile(cover(account, id)).delete()
    }

    suspend fun metadata(ids: List<UUID>): Map<UUID, EditorTrack> =
        (tracks.read(ids.distinct()) as? DomainResult.Success)?.value.orEmpty()
            .associate { it.id to EditorTrack(it.id, it.title, it.artists, it.credits) }

    suspend fun saveDraft(
        scope: LocalAccountScope.Account, id: UUID, input: PlaylistInput, known: LocalContentDraft?, revision: Long?,
    ) = if (known?.input == LocalContentInput.Playlist(input) && known.basedOnServerRevision == revision) {
        DomainResult.Success(known)
    } else drafts.save(scope, id, LocalContentInput.Playlist(input), known?.revision, revision)

    suspend fun saveOnline(account: UUID, draft: LocalContentDraft, input: PlaylistInput) =
        library.save(MutationIdentity(account, draft.id, onlinePlaylistKey(account, draft, input),
            draft.basedOnServerRevision), input)
}

internal fun onlinePlaylistKey(account: UUID, draft: LocalContentDraft, input: PlaylistInput): UUID {
    if (draft.input == LocalContentInput.Playlist(input)) draft.requestKey?.let { return it }
    val fields = listOf(account, draft.id, draft.revision, draft.basedOnServerRevision, input.title, input.description,
        input.visibility, input.coverPath, input.trackIds, input.genreIds, input.tagIds)
    val payload = fields.joinToString("") { field ->
        if (field == null) "-" else field.toString().let { "${it.length}:$it" }
    }
    return UUID.nameUUIDFromBytes(payload.encodeToByteArray())
}

private const val JPEG_QUALITY = 90
