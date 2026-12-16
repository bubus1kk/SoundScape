package com.soundscape.app.navigation

import androidx.lifecycle.ViewModel
import com.soundscape.app.core.data.ArtistCatalog
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
internal class ArtistTracksViewModel @Inject constructor(private val catalog: ArtistCatalog) : ViewModel() {
    suspend fun credits(track: UUID) = catalog.credits(track)
    suspend fun tracks(artist: UUID) = catalog.tracks(artist)
}
