package com.soundscape.app.core.data

import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MediaImageRequest
import com.soundscape.app.core.domain.model.MediaObjectType
import com.soundscape.app.core.network.DiscoveryCandidatesDto
import com.soundscape.app.core.network.MapContentApi
import com.soundscape.app.core.network.MediaRequestDto
import com.soundscape.app.core.network.NetworkConfig
import com.soundscape.app.core.network.PublicCoverApi
import dagger.Lazy
import javax.inject.Inject

/** Checks the same public projection that edge_media_path uses, bypassing retained account data. */
class PublicCoverSource @Inject constructor(
    private val api: Lazy<PublicCoverApi>,
    private val map: Lazy<MapContentApi>,
    private val call: RemoteCall,
    config: NetworkConfig,
) {
    val origin = config.url

    suspend fun publishedPath(request: MediaImageRequest): DomainResult<String?> {
        require(request.shareToken == null)
        val id = request.objectId.toString()
        return when (request.objectType) {
            MediaObjectType.PLAYLIST -> call.execute({ api.get().playlist("eq.$id") }) { rows ->
                rows.singleOrNull()?.takeIf {
                    it.id == id && it.editorial && it.visibility == "PUBLIC" && !it.published.isNullOrBlank()
                }?.path
            }
            MediaObjectType.PLACE -> call.execute({
                map.get().discoveryCandidates(DiscoveryCandidatesDto(2, 0, id))
            }) { page ->
                page.items.singleOrNull {
                    it.id == id && it.kind == "CITY" && it.isEditorialCity
                }?.coverPath
            }
            else -> error("Unsupported cover kind")
        }
    }

    suspend fun download(request: MediaImageRequest): DomainResult<MediaBytes> {
        require(request.shareToken == null)
        require(request.objectType in setOf(MediaObjectType.PLAYLIST, MediaObjectType.PLACE))
        val dto = MediaRequestDto(request.objectType.name, request.objectId.toString())
        return call.execute({ api.get().image(dto).awaitImage() }) { it }
    }
}
