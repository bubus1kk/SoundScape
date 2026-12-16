package com.soundscape.app.core.domain.model

import java.util.UUID

data class GenerationOptions(
    val count: Int = 10,
    val onlyInApp: Boolean = false,
    val genre: String? = null,
    val mood: String? = null,
    val genreIds: List<Int> = emptyList(),
    val moodIds: List<Int> = emptyList(),
)

sealed interface GenerationRequest {
    val options: GenerationOptions

    data class Quick(val prompt: String, override val options: GenerationOptions = GenerationOptions()) :
        GenerationRequest

    data class Advanced(val prompt: String? = null, override val options: GenerationOptions = GenerationOptions()) :
        GenerationRequest

    data class Place(
        val placeId: UUID? = null,
        override val options: GenerationOptions = GenerationOptions(),
        val prompt: String? = null,
        val musicPinId: UUID? = null,
    ) : GenerationRequest

    data class Journey(
        val stops: List<JourneyStop>,
        override val options: GenerationOptions = GenerationOptions(),
        val route: JourneyRoute? = null,
    ) : GenerationRequest
}

data class GeneratedItem(
    val trackId: UUID,
    val reason: String? = null,
    val availability: TrackAvailability? = null,
)

enum class GenerationResultIssue { MISSING_TITLE, EMPTY, TOO_MANY, DUPLICATE_TRACK, IN_APP_REQUIRED, SERVER_REJECTED }

data class GeneratedPlaylistDraft(
    val title: String,
    val description: String,
    val items: List<GeneratedItem>,
    val warnings: List<String> = emptyList(),
) {
    fun validate(options: GenerationOptions): DomainResult<Unit> {
        val issue = when {
            title.isBlank() -> GenerationResultIssue.MISSING_TITLE
            items.isEmpty() -> GenerationResultIssue.EMPTY
            items.size > options.count -> GenerationResultIssue.TOO_MANY
            items.distinctBy { it.trackId }.size != items.size -> GenerationResultIssue.DUPLICATE_TRACK
            options.onlyInApp && items.any { it.availability != TrackAvailability.IN_APP } ->
                GenerationResultIssue.IN_APP_REQUIRED
            else -> return DomainResult.Success(Unit)
        }
        return DomainResult.Failure(DomainError.InvalidGeneration(issue))
    }

    fun add(track: Track): DomainResult<GeneratedPlaylistDraft> {
        val validation = track.validate()
        return when {
            validation is DomainResult.Failure -> validation
            items.any { it.trackId == track.id } -> invalid("trackIds", "duplicates")
            items.size >= MAX_CONTENT_TRACKS -> invalid("trackIds", "count_1_to_100")
            else -> {
                val item = GeneratedItem(track.id, availability = track.availability)
                DomainResult.Success(copy(items = items + item))
            }
        }
    }

    fun remove(trackId: UUID): GeneratedPlaylistDraft = copy(items = items.filterNot { it.trackId == trackId })

    fun move(trackId: UUID, index: Int): DomainResult<GeneratedPlaylistDraft> {
        val item = items.find { it.trackId == trackId }
        return when {
            item == null -> DomainResult.Failure(DomainError.NotFound)
            index !in items.indices -> invalid("index", "outside_draft")
            else -> DomainResult.Success(copy(items = items.toMutableList().apply { remove(item); add(index, item) }))
        }
    }

    fun toPlaylistInput(visibility: Visibility): PlaylistInput =
        PlaylistInput(title, visibility, items.map { it.trackId }, description)
}
