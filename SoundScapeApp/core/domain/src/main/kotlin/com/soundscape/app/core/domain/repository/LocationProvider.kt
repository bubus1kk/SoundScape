package com.soundscape.app.core.domain.repository

import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoPoint

interface LocationProvider {
    suspend fun currentLocation(): DomainResult<GeoPoint>
}
