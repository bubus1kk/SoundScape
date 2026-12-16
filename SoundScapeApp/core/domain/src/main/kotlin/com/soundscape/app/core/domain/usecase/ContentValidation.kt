package com.soundscape.app.core.domain.usecase

import com.soundscape.app.core.domain.model.DiaryInput
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.invalid
import com.soundscape.app.core.domain.model.JourneyInput
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.MAX_CONTENT_TRACKS
import com.soundscape.app.core.domain.model.MAX_DIARY_PHOTOS
import com.soundscape.app.core.domain.model.MAX_JOURNEY_STOPS
import com.soundscape.app.core.domain.model.MAX_PIN_PHOTOS
import com.soundscape.app.core.domain.model.MAX_PLAYLIST_DESCRIPTION
import com.soundscape.app.core.domain.model.MAX_PLAYLIST_FACETS
import com.soundscape.app.core.domain.model.MIN_JOURNEY_STOPS
import com.soundscape.app.core.domain.model.MusicPinInput
import com.soundscape.app.core.domain.model.flatMap
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.validateAttachments
import com.soundscape.app.core.domain.model.validateTitle

internal fun validatePlaylist(input: PlaylistInput): DomainResult<Unit> = validateTitle(input.title).flatMap {
    when {
        (input.description?.length ?: 0) > MAX_PLAYLIST_DESCRIPTION -> invalid("description", "max_2000")
        input.trackIds.size !in 1..MAX_CONTENT_TRACKS -> invalid("trackIds", "count_1_to_100")
        else -> validateIds(input.genreIds, "genreIds", MAX_PLAYLIST_FACETS).flatMap {
            validateIds(input.tagIds, "tagIds", MAX_PLAYLIST_FACETS)
        }
    }
}

internal fun validatePin(input: MusicPinInput): DomainResult<Unit> =
    validateTitle(input.title).flatMap { validateAttachments(input.trackIds, input.photos, MAX_PIN_PHOTOS) }

/** Validates the incomplete editor draft before converting it to a writable pin. */
fun LocalContentInput.Pin.validatedInput(): DomainResult<MusicPinInput> {
    val point = coordinates ?: return invalid("coordinates", "required")
    val input = MusicPinInput(
        title = title,
        coordinates = point,
        trackIds = trackIds,
        visibility = visibility,
        photos = photos,
        description = description,
        visitDate = visitDate,
    )
    return validatePin(input).flatMap { DomainResult.Success(input) }
}

fun validateDiary(input: DiaryInput): DomainResult<Unit> = validateTitle(input.title).flatMap {
    when {
        input.locationName != null && input.locationName.isBlank() -> invalid("locationName", "blank")
        input.locationName == null && input.coordinates == null && input.musicPinId == null ->
            invalid("location", "required")
        else -> validateAttachments(input.trackIds, input.photos, MAX_DIARY_PHOTOS)
    }
}

internal fun validateJourney(input: JourneyInput): DomainResult<Unit> =
    validateTitle(input.title).flatMap {
        if (input.stops.size !in MIN_JOURNEY_STOPS..MAX_JOURNEY_STOPS) invalid("stops", "count_2_to_50")
        else DomainResult.Success(Unit)
    }
