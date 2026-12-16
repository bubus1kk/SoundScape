package com.soundscape.app.core.domain.repository

import com.soundscape.app.core.domain.model.CopiedPlaylist
import com.soundscape.app.core.domain.model.CreatedShare
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MediaShareToken
import com.soundscape.app.core.domain.model.OpenedShare
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.PublicCollectionItem
import com.soundscape.app.core.domain.model.SavedPlaylistLink
import com.soundscape.app.core.domain.model.ShareKind
import com.soundscape.app.core.domain.model.ShareLookup
import com.soundscape.app.core.domain.model.ShareTarget
import com.soundscape.app.core.domain.model.SharedPlaylist
import com.soundscape.app.core.domain.model.SocialState
import com.soundscape.app.core.domain.model.SocialTarget
import com.soundscape.app.core.domain.model.Track
import java.time.Instant
import java.util.UUID

interface ShareRepository {
    suspend fun create(target: ShareTarget, expiresAt: Instant? = null): DomainResult<CreatedShare>

    suspend fun revoke(shareId: UUID): DomainResult<Unit>

    suspend fun open(lookup: ShareLookup): DomainResult<OpenedShare>

    suspend fun openPlaylist(id: UUID, token: MediaShareToken): DomainResult<SharedPlaylist> =
        DomainResult.Failure(DomainError.InvalidShare)
}

interface SocialRepository {
    suspend fun read(target: SocialTarget): DomainResult<SocialState>

    suspend fun set(target: SocialTarget, active: Boolean): DomainResult<SocialState>

    suspend fun favorites(page: PageRequest): DomainResult<Page<Track>>

    suspend fun savedPlaylists(page: PageRequest): DomainResult<Page<SavedPlaylistLink>>

    suspend fun copyPlaylist(sourceId: UUID, copyId: UUID, idempotencyKey: UUID): DomainResult<CopiedPlaylist>

    suspend fun publicCollection(
        profileId: UUID,
        kind: ShareKind,
        page: PageRequest,
    ): DomainResult<Page<PublicCollectionItem>>
}
