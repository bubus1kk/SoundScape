package com.soundscape.app.presentation.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.presentation.home.HomeLayout
import java.util.UUID

@Composable
fun LibraryScreen(
    state: LibraryState,
    layout: HomeLayout,
    offline: Boolean,
    actions: LibraryActions,
    playlistCover: @Composable (UUID, Modifier) -> Unit,
    playbackAvailable: Boolean,
) {
    var filter by rememberSaveable { mutableStateOf(LibraryFilter.All) }
    var grid by rememberSaveable { mutableStateOf(false) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val guest = state.owner == null
    val portrait = layout == HomeLayout.Portrait
    val landscape = layout == HomeLayout.Landscape
    val rows = state.rows(filter)
    val choose: (LibraryFilter) -> Unit = { filter = it }
    val create: () -> Unit = { if (guest) actions.signIn() else creating = true }
    Column(Modifier.fillMaxSize().background(SoundScapeTheme.colors.background).testTag("library-screen")) {
        if (!portrait) LibraryWideHeader(layout, actions)
        Row(Modifier.weight(1f).fillMaxWidth()) {
            if (landscape && !guest) LibraryLandscapeSidebar(filter, choose, create)
            Box(Modifier.weight(1f).fillMaxSize()) {
                LibraryFeed(
                    LibraryFeedOptions(layout, offline, grid), state, filter, rows, choose, { grid = it },
                    actions, { selectedId = it.id.toString() }, playlistCover, playbackAvailable,
                )
                when {
                    portrait -> LibraryCreateButton(create, Modifier.align(Alignment.BottomEnd).padding(16.dp))
                    !landscape -> LibraryWideCreate(create, Modifier.align(Alignment.BottomCenter).padding(24.dp))
                }
            }
        }
    }
    if (creating && !guest) LibraryCreateSheet(actions.createPlaylist?.let { createPlaylist ->
        { creating = false; createPlaylist() }
    }) { creating = false }
    val selection = rows.firstOrNull { it.id.toString() == selectedId } as? LibraryItem.Playlist
    if (selection != null && !guest) LibraryPlaylistMenu(selection, offline, { selectedId = null }, {
        selectedId = null
        actions.openSaved(selection)
    }, edit = actions.editPlaylist?.takeUnless { selection.saved || selection.summary.isEditorial }?.let { edit ->
        { selectedId = null; edit(selection) }
    }) { mutation ->
        selectedId = null
        actions.mutate(selection, mutation)
    }
}

private data class LibraryFeedOptions(val layout: HomeLayout, val offline: Boolean, val grid: Boolean)

@Composable
private fun LibraryFeed(
    options: LibraryFeedOptions,
    state: LibraryState,
    filter: LibraryFilter,
    rows: List<LibraryItem>,
    selectFilter: (LibraryFilter) -> Unit,
    selectGrid: (Boolean) -> Unit,
    actions: LibraryActions,
    menu: (LibraryItem) -> Unit,
    cover: @Composable (UUID, Modifier) -> Unit,
    playbackAvailable: Boolean,
) {
    val portrait = options.layout == HomeLayout.Portrait
    val tablet = options.layout == HomeLayout.Tablet
    val guest = state.owner == null
    val horizontal = if (tablet) 24.dp else if (portrait) 16.dp else 14.dp
    key(filter, options.grid) {
        LazyColumn(
            Modifier.fillMaxSize().testTag("library-feed"),
            state = rememberLazyListState(),
            contentPadding = PaddingValues(start = horizontal, end = horizontal,
                bottom = if (options.layout == HomeLayout.Landscape) 16.dp else 84.dp),
            verticalArrangement = Arrangement.spacedBy(if (portrait) 16.dp else 8.dp),
        ) {
            if (portrait) item("header") { LibraryPortraitHeader(actions.profile) }
            if (guest) {
                item("guest") {
                    LibraryCenteredNotice(LibraryNotice.Guest, actions.signIn, Modifier.fillParentMaxHeight())
                }
            } else {
                if (portrait) item("controls") {
                    LibraryPortraitControls(filter, options.grid, selectFilter, selectGrid)
                }
                if (tablet) item("controls") { LibraryTabletControls(filter, selectFilter) }
                if (!portrait) item("title") { LibraryWideSectionTitle(filter) }
                libraryItems(state, options, filter, rows, selectFilter, actions, menu, cover, playbackAvailable)
            }
        }
    }
}

private fun LazyListScope.libraryItems(
    state: LibraryState,
    options: LibraryFeedOptions,
    filter: LibraryFilter,
    rows: List<LibraryItem>,
    selectFilter: (LibraryFilter) -> Unit,
    actions: LibraryActions,
    menu: (LibraryItem) -> Unit,
    cover: @Composable (UUID, Modifier) -> Unit,
    playbackAvailable: Boolean,
) {
    val portrait = options.layout == HomeLayout.Portrait
    val pages = state.sources(filter).map(state::page)
    val favorites = state.page(LibrarySource.Favorites).items
    val favoriteShortcut = filter == LibraryFilter.All && (favorites.isNotEmpty() || (!portrait && rows.isNotEmpty()))
    val content = rows.isNotEmpty() || favoriteShortcut
    val loading = pages.any(LibraryPage::loading)
    val failed = pages.any { it.error != null }
    when {
        content -> {
            if (options.offline || failed || loading) item("status") {
                LibraryStatusBanner(options.offline, failed, actions.retry)
            }
            libraryRows(options, rows, favoriteShortcut, selectFilter, actions, menu, cover, playbackAvailable)
            item("more") { LibraryLoadMore(state, filter, actions.loadMore) }
        }
        loading && !options.offline -> items(SKELETON_COUNT) { LibraryLoadingRow() }
        else -> item("empty") {
            val notice = LibraryNotice.forState(filter, options.offline, failed)
            val fraction = if (portrait) PORTRAIT_EMPTY_FRACTION else WIDE_EMPTY_FRACTION
            LibraryCenteredNotice(notice, actions.retry, Modifier.fillParentMaxHeight(fraction))
        }
    }
}

private fun LazyListScope.libraryRows(
    options: LibraryFeedOptions,
    rows: List<LibraryItem>,
    favoriteShortcut: Boolean,
    selectFilter: (LibraryFilter) -> Unit,
    actions: LibraryActions,
    menu: (LibraryItem) -> Unit,
    cover: @Composable (UUID, Modifier) -> Unit,
    playbackAvailable: Boolean,
) {
    val portrait = options.layout == HomeLayout.Portrait
    val openFavorites = { selectFilter(LibraryFilter.Favorites) }
    if (portrait && options.grid) {
        val tiles = if (favoriteShortcut) listOf(null) + rows else rows
        items(tiles.chunked(2), key = { "grid/" + (it.first()?.id ?: "favorites") }) {
            LibraryGridRow(it, openFavorites, menu, actions, cover)
        }
    } else {
        if (favoriteShortcut) item("favorites-link") { LibraryFavoritesRow(portrait, openFavorites) }
        items(rows, key = { "${it::class.simpleName}/${it.id}" }) {
            LibraryItemRow(it, options.layout, playbackAvailable, menu, actions, cover)
        }
    }
}

private const val SKELETON_COUNT = 6
private const val PORTRAIT_EMPTY_FRACTION = 0.62f
private const val WIDE_EMPTY_FRACTION = 0.70f

@Composable
private fun LibraryLoadMore(state: LibraryState, filter: LibraryFilter, load: (LibrarySource) -> Unit) {
    val candidates = state.sources(filter).filter { filter != LibraryFilter.All || it != LibrarySource.Favorites }
    val available = candidates.associateWith(state::page)
        .filterValues { it.nextOffset != null && it.nextOffset > 0 && !it.loading && it.error == null }
    LaunchedEffect(available.mapValues { it.value.nextOffset }) {
        available.keys.forEach(load)
    }
}

internal fun Modifier.libraryNoticeWidth() = widthIn(max = 440.dp).fillMaxWidth()
