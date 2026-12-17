package com.soundscape.app.core.domain.usecase

import com.soundscape.app.core.domain.model.CopiedPlaylist
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.invalid
import com.soundscape.app.core.domain.repository.SocialRepository
import java.util.UUID

class CopyPublicPlaylistUseCase(private val social: SocialRepository) {
    suspend operator fun invoke(sourceId: UUID, copyId: UUID, idempotencyKey: UUID): DomainResult<CopiedPlaylist> {
        if (sourceId == copyId) return invalid("copyId", "must_differ_from_source")
        return social.copyPlaylist(sourceId, copyId, idempotencyKey)
    }
}
