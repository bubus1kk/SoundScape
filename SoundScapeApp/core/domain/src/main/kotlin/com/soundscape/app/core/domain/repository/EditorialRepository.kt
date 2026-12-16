package com.soundscape.app.core.domain.repository

import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.EditorialContent
import com.soundscape.app.core.domain.model.EditorialDraft
import com.soundscape.app.core.domain.model.EditorialReadiness
import com.soundscape.app.core.domain.model.EditorialRevision
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.domain.model.MusicPlace
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PageRequest
import java.util.UUID

interface EditorialRepository {
    suspend fun cities(page: PageRequest): DomainResult<Page<MusicPlace>>

    suspend fun draft(placeId: UUID): DomainResult<EditorialDraft>

    suspend fun save(expected: EditorialRevision, content: EditorialContent): DomainResult<EditorialDraft>

    suspend fun check(expected: EditorialRevision): DomainResult<EditorialReadiness>

    suspend fun uploadCover(placeId: UUID, image: MediaReference): DomainResult<String>
}

interface EditorialPublication {
    suspend fun approve(expected: EditorialRevision): DomainResult<EditorialDraft>

    suspend fun publish(expected: EditorialRevision): DomainResult<EditorialDraft>

    suspend fun unpublish(expected: EditorialRevision): DomainResult<EditorialDraft>
}
