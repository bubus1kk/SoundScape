package com.soundscape.app.core.domain.usecase

import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoBounds
import com.soundscape.app.core.domain.model.MapPlace
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.repository.VisiblePlacesReader

class GetVisiblePlacesUseCase(private val places: VisiblePlacesReader) {
    suspend operator fun invoke(bounds: GeoBounds, page: PageRequest = PageRequest()): DomainResult<Page<MapPlace>> {
        val validation = validatePage(page, MAX_PLACE_PAGE_SIZE)
        if (validation is DomainResult.Failure) return validation
        return places.getVisible(bounds, page)
    }
}
