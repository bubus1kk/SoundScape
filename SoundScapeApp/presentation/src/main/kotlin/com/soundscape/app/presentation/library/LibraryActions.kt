package com.soundscape.app.presentation.library

data class LibraryActions(
    val profile: () -> Unit,
    val search: () -> Unit,
    val signIn: () -> Unit,
    val retry: () -> Unit,
    val loadMore: (LibrarySource) -> Unit,
    val play: (LibraryItem) -> Unit,
    val openSaved: (LibraryItem.Playlist) -> Unit,
    val mutate: (LibraryItem.Playlist, LibraryMutation) -> Unit,
    val createPlaylist: (() -> Unit)? = null,
    val editPlaylist: ((LibraryItem.Playlist) -> Unit)? = null,
    val openJourney: ((java.util.UUID) -> Unit)? = null,
    val openDraft: ((LibraryItem.Draft) -> Unit)? = null,
)

enum class LibraryMutation { Copy, Unsave }
