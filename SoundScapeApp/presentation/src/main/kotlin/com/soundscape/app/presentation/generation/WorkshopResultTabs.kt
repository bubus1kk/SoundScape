package com.soundscape.app.presentation.generation

import kotlinx.coroutines.flow.Flow

class WorkshopResultTabs(val requests: Flow<String>, val open: (String) -> Unit)
