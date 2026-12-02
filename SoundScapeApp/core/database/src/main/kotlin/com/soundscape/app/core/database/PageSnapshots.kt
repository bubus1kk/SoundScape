package com.soundscape.app.core.database

import androidx.room.Embedded

/** A catalog track and the timestamp of its last stored search page. */
data class PublicTrackSnapshot(@Embedded val track: CachedTrackEntity, val refreshedAt: Long)

data class MapPageSnapshot(val header: CachedQueryPageEntity, val items: List<CachedMapPlaceEntity>)
data class TrackPageSnapshot(val header: CachedQueryPageEntity, val items: List<CachedTrackEntity>)
