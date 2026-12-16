package com.soundscape.app.core.domain.repository

import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.LocalContentDraft
import com.soundscape.app.core.domain.model.LocalContentInput
import java.util.UUID
import kotlinx.coroutines.flow.Flow

interface LocalContentDrafts {
    fun observe(scope: LocalAccountScope): Flow<List<LocalContentDraft>>

    suspend fun save(
        scope: LocalAccountScope,
        id: UUID,
        input: LocalContentInput,
        expectedRevision: Long?,
        basedOnServerRevision: Long?,
    ): DomainResult<LocalContentDraft>

    suspend fun delete(scope: LocalAccountScope, id: UUID, expectedRevision: Long): DomainResult<Unit>
}
