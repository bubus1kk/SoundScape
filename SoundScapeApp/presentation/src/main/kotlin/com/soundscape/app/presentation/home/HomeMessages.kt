package com.soundscape.app.presentation.home

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.presentation.R

internal fun errorText(error: DomainError) = when (error) {
    DomainError.Network -> R.string.home_offline
    DomainError.Timeout -> R.string.home_timeout
    is DomainError.RateLimited -> R.string.home_rate_limited
    else -> R.string.home_refresh_error
}

internal fun contentNoticeText(error: DomainError?) = when (error) {
    null -> R.string.home_cached
    DomainError.Network -> R.string.home_cache_offline
    DomainError.Timeout -> R.string.home_cache_timeout
    is DomainError.RateLimited -> R.string.home_cache_rate_limited
    else -> R.string.home_cache_error
}
