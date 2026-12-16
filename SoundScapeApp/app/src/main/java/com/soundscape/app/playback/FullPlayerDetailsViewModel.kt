package com.soundscape.app.playback

import androidx.lifecycle.ViewModel
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.repository.AudioCache
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.core.domain.repository.TrackMetadata
import com.soundscape.app.core.domain.repository.TrackMetadataReader
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
internal class FullPlayerDetailsViewModel @Inject constructor(
    private val cache: AudioCache,
    private val metadata: TrackMetadataReader,
    private val profile: ProfileSession,
) : ViewModel() {
    val identity = profile.signInIdentity

    suspend fun isCached(id: UUID): Boolean = optionalStorage { cache.read(id) }?.complete == true

    suspend fun readTrack(id: UUID): TrackMetadata? =
        (metadata.read(listOf(id)) as? DomainResult.Success)?.value?.firstOrNull { it.id == id }
}
