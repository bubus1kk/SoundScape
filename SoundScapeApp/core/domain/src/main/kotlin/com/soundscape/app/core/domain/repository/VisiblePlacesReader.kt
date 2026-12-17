package com.soundscape.app.core.domain.repository

import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoBounds
import com.soundscape.app.core.domain.model.MapPlace
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PageRequest

interface VisiblePlacesReader {
    suspend fun getVisible(bounds: GeoBounds, page: PageRequest = PageRequest()): DomainResult<Page<MapPlace>>
}
