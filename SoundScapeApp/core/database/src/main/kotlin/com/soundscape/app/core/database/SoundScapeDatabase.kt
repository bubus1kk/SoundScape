package com.soundscape.app.core.database

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase

@Database(entities = [CacheQueryEntity::class, CachedQueryPageEntity::class,
    CachedMapPlaceEntity::class, CachedTrackEntity::class,
    MapPageItemEntity::class, TrackPageItemEntity::class, DiaryDraftEntity::class, DiaryDraftTrackEntity::class,
    DiaryDraftPhotoEntity::class, ListeningEventEntity::class, ListeningPreferenceEntity::class,
    ContentDraftEntity::class, ContentDraftPhotoEntity::class, SyncOperationEntity::class,
    OfflineMetadataEntity::class, SyncDependencyEntity::class],
    version = 3, exportSchema = true, autoMigrations = [AutoMigration(from = 2, to = 3)])
abstract class SoundScapeDatabase : RoomDatabase() {
    abstract fun cacheDao(): CacheDao
    abstract fun diaryDraftDao(): DiaryDraftDao
    /** Returns the DAO for account-scoped listening data. */
    abstract fun listeningHistoryDao(): ListeningHistoryDao
    /** Returns the DAO for typed editor snapshots. */
    abstract fun offlineDraftDao(): OfflineDraftDao
    /** Returns the ordered attachment links for generic drafts. */
    abstract fun offlineDraftPhotosDao(): OfflineDraftPhotosDao
    /** Returns the DAO for durable account-scoped mutations. */
    abstract fun syncOperationDao(): SyncOperationDao
    /** Returns the DAO for locally retained content reads. */
    abstract fun offlineMetadataDao(): OfflineMetadataDao
}
