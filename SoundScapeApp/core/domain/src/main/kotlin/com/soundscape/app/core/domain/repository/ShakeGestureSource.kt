package com.soundscape.app.core.domain.repository

import kotlinx.coroutines.flow.Flow

interface ShakeGestureSource {
    val events: Flow<Unit>
}
