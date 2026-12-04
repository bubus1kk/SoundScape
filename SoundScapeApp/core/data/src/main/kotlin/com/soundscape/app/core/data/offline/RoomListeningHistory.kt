package com.soundscape.app.core.data.offline

import com.soundscape.app.core.database.ListeningHistoryDao
import com.soundscape.app.core.database.CacheDao
import com.soundscape.app.core.database.ListeningPreferenceEntity
import com.soundscape.app.core.data.cache.toDomain
import com.soundscape.app.core.domain.model.CachedTrackMetadata
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.ListeningEvent
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.repository.ListeningHistory
import com.soundscape.app.core.domain.repository.LocalContentDrafts
import com.soundscape.app.core.domain.repository.SyncOutbox
import com.soundscape.app.core.domain.repository.TrackMetadataCache
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private const val MAX_PAGE_SIZE = 100

/** Maps the domain history port to the device-only Room database. */
internal class RoomListeningHistory @Inject constructor(private val dao: ListeningHistoryDao) : ListeningHistory {
    override fun recentTracks(scope: LocalAccountScope, limit: Int) =
        dao.recentTracks(scope.storageKey(), limit.coerceIn(1, MAX_PAGE_SIZE))
            .map<List<String>, DomainResult<List<UUID>>> { ids -> offlineStorage { ids.map(UUID::fromString) } }
            .catch { failure ->
                if (failure is CancellationException) throw failure
                emit(DomainResult.Failure(DomainError.Unexpected))
            }

    override fun enabled(scope: LocalAccountScope) =
        dao.enabled(scope.storageKey()).map { it ?: true }.distinctUntilChanged()

    override suspend fun list(scope: LocalAccountScope, page: PageRequest): DomainResult<Page<ListeningEvent>> {
        if (page.limit !in 1..MAX_PAGE_SIZE || page.offset < 0) {
            return DomainResult.Failure(DomainError.Validation("page", "out_of_range"))
        }
        return offlineStorage {
            val rows = dao.list(scope.storageKey(), page.limit + 1, page.offset)
            val events = rows.take(page.limit).map {
                ListeningEvent(UUID.fromString(it.id), UUID.fromString(it.trackId), Instant.ofEpochMilli(it.playedAt))
            }
            Page(events, rows.size > page.limit)
        }
    }

    override suspend fun record(scope: LocalAccountScope, event: ListeningEvent) = offlineStorage {
        dao.record(scope.storageKey(), event.id.toString(), event.trackId.toString(), event.playedAt.toEpochMilli())
    }

    override suspend fun setEnabled(scope: LocalAccountScope, enabled: Boolean) = offlineStorage {
        dao.setPreference(ListeningPreferenceEntity(scope.storageKey(), enabled))
    }

    override suspend fun delete(scope: LocalAccountScope, id: UUID) = offlineStorage {
        dao.delete(scope.storageKey(), id.toString())
    }

    override suspend fun clear(scope: LocalAccountScope) = offlineStorage { dao.clear(scope.storageKey()) }
}

/** Local history has a single device database implementation. */
@Module
@InstallIn(SingletonComponent::class)
internal interface LocalOfflineModule {
    @Binds fun listeningHistory(implementation: RoomListeningHistory): ListeningHistory
    @Binds fun metadata(implementation: RoomTrackMetadata): TrackMetadataCache
    @Binds fun drafts(implementation: RoomContentDrafts): LocalContentDrafts
    @Binds fun outbox(implementation: RoomSyncOutbox): SyncOutbox
}

/** Reads the existing public catalog cache by recording ID. */
internal class RoomTrackMetadata @Inject constructor(private val dao: CacheDao) : TrackMetadataCache {
    override suspend fun read(trackId: UUID): CachedTrackMetadata? =
        (offlineStorage {
            dao.publicTrack(trackId.toString())?.let {
                CachedTrackMetadata(it.track.toDomain(), Instant.ofEpochMilli(it.refreshedAt))
            }
        } as? DomainResult.Success)?.value
}

internal fun LocalAccountScope.storageKey() = when (this) {
    LocalAccountScope.Guest -> "guest"
    is LocalAccountScope.Account -> userId.toString()
}

internal suspend inline fun <T> offlineStorage(block: () -> T): DomainResult<T> = try {
    DomainResult.Success(block())
} catch (error: CancellationException) {
    throw error
} catch (_: Exception) {
    DomainResult.Failure(DomainError.Unexpected)
}
