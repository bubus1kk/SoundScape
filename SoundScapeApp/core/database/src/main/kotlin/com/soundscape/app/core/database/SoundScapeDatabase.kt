package com.soundscape.app.core.database

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase

@Database(entities = [CacheQueryEntity::class, CachedQueryPageEntity::class,
    CachedMapPlaceEntity::class, CachedTrackEntity::class,
    MapPageItemEntity::class, TrackPageItemEntity::class, DiaryDraftEntity::class, DiaryDraftTrackEntity::class,
    DiaryDraftPhotoEntity::class, ListeningEventEntity::class, ListeningPreferenceEntity::class,
    ContentDraftEntity::class, ContentDraftPhotoEntity::class, EntryEditEntity::class,
    OfflineMetadataEntity::class],
    version = 4, exportSchema = true, autoMigrations = [AutoMigration(from = 2, to = 3)])
abstract class SoundScapeDatabase : RoomDatabase() {
    abstract fun cacheDao(): CacheDao
    abstract fun diaryDraftDao(): DiaryDraftDao
    abstract fun listeningHistoryDao(): ListeningHistoryDao
    abstract fun offlineDraftDao(): OfflineDraftDao
    abstract fun offlineDraftPhotosDao(): OfflineDraftPhotosDao
    abstract fun entryEditDao(): EntryEditDao
    abstract fun offlineMetadataDao(): OfflineMetadataDao
}
