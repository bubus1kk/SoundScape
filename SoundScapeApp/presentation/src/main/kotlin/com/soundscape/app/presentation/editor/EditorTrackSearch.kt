package com.soundscape.app.presentation.editor

data class EditorTrackSearch(
    val query: String = "",
    val results: List<EditorTrack> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false,
    val more: Boolean = false,
)
