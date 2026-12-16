package com.soundscape.app.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.soundscape.app.core.domain.model.DiaryDraftInput
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.Visibility
import java.time.LocalDate
import java.util.UUID

internal data class DiaryFormActions(
    val back: () -> Unit,
    val save: (Boolean) -> Unit,
    val addPhoto: (() -> Unit)? = null,
    val delete: (() -> Unit)? = null,
)

internal data class DiaryFormStatus(
    val busy: Boolean, val offline: Boolean, val error: Boolean,
    val editing: Boolean = false, val conflict: Boolean = false, val cause: DomainError? = null,
) {
    fun saveLocally(valid: Boolean) = offline || conflict || !valid
}

internal class DiaryFormState(val initial: DiaryDraftInput) {
    var title by mutableStateOf(initial.title)
    var body by mutableStateOf(initial.body)
    var place by mutableStateOf(initial.locationName.orEmpty())
    var date by mutableStateOf(initial.eventDate)
    var tracks by mutableStateOf(initial.trackIds)
    var pin by mutableStateOf(initial.musicPinId)
    var point by mutableStateOf(initial.coordinates)
    var visibility by mutableStateOf(initial.visibility)
    var removed by mutableStateOf(emptyList<Int>())
    var photoKeys by mutableStateOf<List<String>?>(null)
    var pinVisibility by mutableStateOf<Visibility?>(null)
    val restrictedPin get() = pin != null && visibility != Visibility.PRIVATE &&
        pinVisibility != null && pinVisibility != Visibility.PUBLIC
    var pinTitle by mutableStateOf("")
    val valid get() = title.isNotBlank() && date != null && tracks.isNotEmpty() &&
        (place.isNotBlank() || point != null || pin != null)

    fun moveTrack(from: Int, to: Int) {
        if (from in tracks.indices && to in tracks.indices && from != to) {
            tracks = tracks.toMutableList().apply { add(to, removeAt(from)) }
        }
    }

    fun updatePhotos(keys: List<String>) {
        if (photoKeys != null && keys != photoKeys) removed = emptyList()
        photoKeys = keys
    }

    fun input(base: DiaryDraftInput) = base.copy(
        title = title, body = body, locationName = place.ifBlank { null }, coordinates = point,
        eventDate = date, trackIds = tracks, musicPinId = pin, visibility = visibility,
        photos = base.photos.filterIndexed { index, _ -> index !in removed },
    )
}

@Composable
internal fun rememberDiaryForm(input: DiaryDraftInput): DiaryFormState {
    val saver = mapSaver(
        save = { state: DiaryFormState ->
            with(state) {
                mapOf("title" to title, "body" to body, "place" to place, "date" to date?.toString(),
                    "tracks" to ArrayList(tracks.map(UUID::toString)), "pin" to pin?.toString(),
                    "visibility" to visibility.name, "removed" to removed.toIntArray(), "pinTitle" to pinTitle,
                    "pinVisibility" to pinVisibility?.name,
                    "photoKeys" to photoKeys?.let { ArrayList(it) },
                    "lat" to point?.latitude, "lng" to point?.longitude)
            }
        },
        restore = { data ->
            DiaryFormState(input).apply {
                title = data["title"] as String
                body = data["body"] as String
                place = data["place"] as String
                date = (data["date"] as? String)?.let(LocalDate::parse)
                tracks = (data["tracks"] as List<*>).map { UUID.fromString(it as String) }
                pin = (data["pin"] as? String)?.let(UUID::fromString)
                pinTitle = data["pinTitle"] as String
                pinVisibility = (data["pinVisibility"] as? String)?.let(Visibility::valueOf)
                visibility = Visibility.valueOf(data["visibility"] as String)
                photoKeys = (data["photoKeys"] as? List<*>)?.filterIsInstance<String>()
                removed = (data["removed"] as IntArray).toList()
                point = (data["lat"] as? Double)?.let {
                    (GeoPoint.create(it, data["lng"] as Double) as? DomainResult.Success)?.value
                }
            }
        },
    )
    return rememberSaveable(saver = saver) { DiaryFormState(input) }
}
