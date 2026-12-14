package com.soundscape.app.core.data

import com.soundscape.app.core.network.PlaylistGenerationApi
import dagger.Lazy
import java.util.UUID
import javax.inject.Inject

class TrackArtworkCatalog @Inject constructor(
    private val api: Lazy<PlaylistGenerationApi>,
    private val remote: RemoteCall,
) {
    suspend fun urls(ids: List<UUID>) =
        remote.execute({ api.get().artwork("in.(${ids.joinToString(",")})") }) { rows ->
            rows.associate { it.id to it.url }
        }
}
