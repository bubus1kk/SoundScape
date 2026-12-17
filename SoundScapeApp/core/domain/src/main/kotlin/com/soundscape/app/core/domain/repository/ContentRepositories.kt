package com.soundscape.app.core.domain.repository

import com.soundscape.app.core.domain.model.DiaryEntry
import com.soundscape.app.core.domain.model.DiaryInput
import com.soundscape.app.core.domain.model.DiaryQuery
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.JourneyInput
import com.soundscape.app.core.domain.model.MusicJourney
import com.soundscape.app.core.domain.model.MusicPin
import com.soundscape.app.core.domain.model.MusicPinInput
import com.soundscape.app.core.domain.model.MusicPlace
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.Playlist
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.PlaylistSummary
import java.util.UUID

enum class ContentScope { PUBLIC, MINE }

interface PlaceCards {
    suspend fun getPlace(id: UUID): DomainResult<MusicPlace>
}

interface PlaylistLibrary : PlaylistRepository {
    suspend fun list(scope: ContentScope, page: PageRequest): DomainResult<Page<PlaylistSummary>>

    suspend fun save(mutation: MutationIdentity, input: PlaylistInput): DomainResult<Playlist>

    suspend fun delete(mutation: MutationIdentity): DomainResult<Unit>
}

interface MusicPins : MusicPinRepository {
    suspend fun get(id: UUID): DomainResult<MusicPin>

    suspend fun listMine(page: PageRequest): DomainResult<Page<MusicPin>>

    suspend fun save(mutation: MutationIdentity, input: MusicPinInput): DomainResult<MusicPin>

    suspend fun delete(mutation: MutationIdentity): DomainResult<Unit>
}

interface MusicDiary : DiaryRepository {
    suspend fun list(query: DiaryQuery): DomainResult<Page<DiaryEntry>>

    suspend fun save(mutation: MutationIdentity, input: DiaryInput): DomainResult<DiaryEntry>

    suspend fun delete(mutation: MutationIdentity): DomainResult<Unit>
}

interface MusicJourneys : JourneyRepository {
    suspend fun get(id: UUID): DomainResult<MusicJourney>

    suspend fun list(scope: ContentScope, page: PageRequest): DomainResult<Page<MusicJourney>>

    suspend fun save(mutation: MutationIdentity, input: JourneyInput): DomainResult<MusicJourney>

    suspend fun delete(mutation: MutationIdentity): DomainResult<Unit>
}
