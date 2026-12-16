package com.soundscape.app.core.domain.repository

import com.soundscape.app.core.domain.model.DomainResult

interface RandomSource {
    fun nextIndex(upperBoundExclusive: Int): DomainResult<Int>
}
