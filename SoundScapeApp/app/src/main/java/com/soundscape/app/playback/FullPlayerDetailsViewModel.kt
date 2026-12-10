package com.soundscape.app.playback

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.repository.AudioCache
import com.soundscape.app.core.domain.repository.AudioDownloads
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.TrackMetadata
import com.soundscape.app.core.domain.repository.TrackMetadataReader
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

@HiltViewModel
internal class FullPlayerDetailsViewModel @Inject constructor(
    private val player: PlaybackCoordinator,
    private val cache: AudioCache,
    private val metadata: TrackMetadataReader,
    private val downloads: AudioDownloads,
    private val profile: ProfileSession,
) : ViewModel() {
    val identity = profile.signInIdentity
    val downloadResults = MutableSharedFlow<Boolean>(extraBufferCapacity = 1)
    private var download: Job? = null

    init {
        viewModelScope.launch { identity.drop(1).collect { download?.cancel() } }
    }

    suspend fun isCached(id: UUID): Boolean = cache.read(id)?.complete == true

    suspend fun readTrack(id: UUID): TrackMetadata? =
        (metadata.read(listOf(id)) as? DomainResult.Success)?.value?.firstOrNull { it.id == id }

    suspend fun canDownload(occurrence: UUID): Boolean = player.downloadGrant(occurrence) != null

    fun download(occurrence: UUID) {
        if (download?.isActive == true) return
        val scope = identity.value
        download = viewModelScope.launch {
            val grant = player.downloadGrant(occurrence)
            if (identity.value != scope) return@launch
            val saved = grant != null && downloads.download(grant) is DomainResult.Success
            if (identity.value == scope) downloadResults.emit(saved)
        }
    }
}
