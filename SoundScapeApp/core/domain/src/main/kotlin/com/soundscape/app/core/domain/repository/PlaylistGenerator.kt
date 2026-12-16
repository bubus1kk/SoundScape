package com.soundscape.app.core.domain.repository

import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeneratedPlaylistDraft
import com.soundscape.app.core.domain.model.GenerationRequest
interface PlaylistGenerator {
    suspend fun generate(request: GenerationRequest): DomainResult<GeneratedPlaylistDraft>
}
