package com.soundscape.app.core.domain.repository

import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MusicPin
import com.soundscape.app.core.domain.model.MusicPinInput
import java.util.UUID

interface MusicPinRepository {
    suspend fun create(id: UUID, input: MusicPinInput): DomainResult<MusicPin>
}
