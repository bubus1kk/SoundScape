package com.soundscape.app.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.PlaylistSummary
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.repository.ContentScope
import com.soundscape.app.core.domain.repository.ListeningHistory
import com.soundscape.app.core.domain.repository.PlaylistLibrary
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.network.ConnectivityChecker
import com.soundscape.app.presentation.home.HomeRecording
import com.soundscape.app.presentation.home.HomeShelf
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch

private const val MIN_RECENT_ARTISTS = 3
private const val HOME_RECENT_COUNT = 6
private const val HOME_PLAYLIST_COUNT = 10

@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
internal class HomeFeedViewModel @Inject constructor(
    private val profile: ProfileSession,
    history: ListeningHistory,
    metadata: HistoryTrackLookup,
    connectivity: ConnectivityChecker,
    private val playlistLibrary: PlaylistLibrary,
    private val playlistReader: com.soundscape.app.core.domain.repository.PlaylistReader,
    private val trackMetadata: com.soundscape.app.core.domain.repository.TrackMetadataReader,
) : ViewModel() {
    val account = profile.accountId
    val identity = profile.signInIdentity
    val playlists = MutableStateFlow(HomeShelf<PlaylistSummary>())
    val artists = MutableStateFlow<List<com.soundscape.app.core.domain.model.ArtistCredit>>(emptyList())
    private var refresh: Job? = null

    val recent = combine(account, identity, ::Pair).flatMapLatest { owner ->
        combine(history.recentTracks(owner.first.localScope(), HOME_RECENT_COUNT),
            connectivity.observeOffline(), ::Pair)
            .transformLatest { (result, offline) ->
                val recordings = when (result) {
                    is DomainResult.Success -> {
                        val tracks = metadata.read(result.value, offline)
                        DomainResult.Success(result.value.map { id ->
                            val details = tracks.getValue(id)
                            HomeRecording(id, details.cached, details.playback.title, details.playback.artist,
                                details.playback.credits)
                        })
                    }
                    is DomainResult.Failure -> result
                }
                if (owns(owner)) emit(owner to recordings)
            }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    init { retry() }

    fun owns(owner: Pair<UUID?, UUID?>): Boolean =
        owner.first == account.value && owner.second == identity.value

    fun retry() {
        if (refresh?.isActive == true) return
        refresh = viewModelScope.launch {
            val result = playlistLibrary.list(ContentScope.PUBLIC, PageRequest(limit = HOME_PLAYLIST_COUNT))
            ensureActive()

            playlists.value = when (result) {
                is DomainResult.Success -> HomeShelf(result.value.items.filter { it.visibility == Visibility.PUBLIC })
                is DomainResult.Failure -> playlists.value.copy(error = result.error)
            }
            val known = (recent.value?.second as? DomainResult.Success)?.value.orEmpty()
                .flatMap { it.credits }.filter { it.id != null }.distinctBy { it.id }
            if (known.size >= MIN_RECENT_ARTISTS) artists.value = known
            if (artists.value.isEmpty() && result is DomainResult.Success) {
                val id = result.value.items.firstOrNull { it.visibility == Visibility.PUBLIC }?.id
                if (id != null) {
                    val read = playlistReader.read(id)
                    val list = ((read.retainedAfter ?: read.result) as? DomainResult.Success)?.value
                    val ids = list?.items.orEmpty().take(20).map { it.track.id }
                    if (ids.isNotEmpty()) {
                        val metadata = trackMetadata.read(ids)
                        artists.value = (metadata as? DomainResult.Success)?.value.orEmpty()
                            .flatMap { it.credits }.filter { it.id != null }.distinctBy { it.id }
                    }
                }
            }
        }
    }
}
