package com.soundscape.app.presentation.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import com.soundscape.app.presentation.generation.JourneyDragState
import com.soundscape.app.presentation.haptics.rememberReorderHaptics
import java.util.UUID

/** Tracks the viewport of the scrolling form so dragging a row can scroll the entire page. */
class TrackOrderState internal constructor(
    internal val drag: JourneyDragState,
    val viewport: Modifier,
) {
    val active get() = drag.active
}

@Composable
fun rememberTrackOrderState(): TrackOrderState {
    val scroll = rememberScrollState()
    val haptics = rememberReorderHaptics()
    return remember(scroll, haptics) {
        val drag = JourneyDragState(scroll, haptics)
        TrackOrderState(drag, Modifier.onGloballyPositioned {
            drag.viewportTop = it.positionInRoot().y
            drag.viewportHeight = it.size.height
        }.verticalScroll(scroll))
    }
}

@Composable
fun OrderedTracks(
    state: TrackOrderState, ids: List<UUID>, tracks: Map<UUID, EditorTrack>, enabled: Boolean,
    move: (Int, Int) -> Unit, remove: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        EditorTrackRows(ids, tracks, enabled, move, remove, state.drag)
    }
}
