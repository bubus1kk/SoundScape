package com.soundscape.app.core.domain.repository

import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MusicSearch
import com.soundscape.app.core.domain.model.Page
import com.soundscape.app.core.domain.model.Track

interface TrackSearcher {
    suspend fun search(parameters: MusicSearch): DomainResult<Page<Track>>
}
