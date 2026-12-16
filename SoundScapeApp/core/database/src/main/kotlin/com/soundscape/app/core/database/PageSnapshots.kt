package com.soundscape.app.core.database

import androidx.room.Embedded

data class PublicTrackSnapshot(@Embedded val track: CachedTrackEntity, val refreshedAt: Long)

data class MapPageSnapshot(val header: CachedQueryPageEntity, val items: List<CachedMapPlaceEntity>)
data class TrackPageSnapshot(val header: CachedQueryPageEntity, val items: List<CachedTrackEntity>)
