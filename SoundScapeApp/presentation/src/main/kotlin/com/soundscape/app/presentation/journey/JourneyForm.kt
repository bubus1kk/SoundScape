package com.soundscape.app.presentation.journey

import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.JourneyInput
import com.soundscape.app.core.domain.model.JourneyRoute
import com.soundscape.app.core.domain.model.JourneyStop
import com.soundscape.app.core.domain.model.JourneyStopContext
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.domain.model.journeyRoutePreview
import java.util.UUID

data class JourneyOwner(val id: UUID, val identity: UUID)

data class Waypoint(
    val stop: JourneyStop, val title: String, val point: GeoPoint?, val isPublic: Boolean,
    val description: String? = null,
)

data class JourneyForm(
    val id: UUID = UUID.randomUUID(),
    val revision: Long? = null,
    val title: String = "",
    val description: String = "",
    val visibility: Visibility = Visibility.PRIVATE,
    val stops: List<Waypoint> = emptyList(),
    val tracks: List<Track> = emptyList(),
    val playlist: UUID? = null,
    val original: List<UUID> = emptyList(),
    val playlistUnavailable: Boolean = false,
    val savedRoute: JourneyRoute? = null,
    val draftRevision: Long? = null,
    val replacement: UUID = UUID.randomUUID(),
) {
    val preview get() = journeyRoutePreview(stops.filter { it.point != null }.map {
        JourneyStopContext(it.stop, it.isPublic)
    }, tracks)

    val valid get() = title.isNotBlank() && title.trim().length <= 150 && description.length <= 2000 &&
        stops.size in 2..50 && stops.distinctBy { it.stop }.size == stops.size &&
        stops.all { it.point != null && (visibility == Visibility.PRIVATE || it.isPublic) } &&
        tracks.size <= 100 && !playlistUnavailable &&
        !(visibility == Visibility.UNLISTED && tracks.isNotEmpty() && tracks.map { it.id } != original)

    fun input(): JourneyInput {
        val ids = tracks.map { it.id }
        val changed = ids != original
        val linked = when {
            !changed -> playlist
            ids.isEmpty() -> null
            else -> replacement
        }
        return JourneyInput(title.trim(), visibility, stops.map { it.stop }, linked, description.trim(),
            ids.takeIf { changed && it.isNotEmpty() })
    }
}

fun journeyFailure(error: DomainError) = when (error) {
    DomainError.Network -> "Нет подключения. Проверьте сеть и повторите попытку."
    DomainError.VersionConflict, is DomainError.RevisionMismatch ->
        "Путешествие на сервере изменилось. Сохраните черновик и откройте сохранённое путешествие заново."
    DomainError.AlreadyExists ->
        "Путешествие или его плейлист уже существует. Проверьте сохранённые путешествия в медиатеке."
    is DomainError.IdempotencyConflict ->
        "Сервер уже получил запрос с другими данными. Сохраните черновик и проверьте путешествие в медиатеке."
    DomainError.NotFound, DomainError.Forbidden -> "Путешествие или выбранный материал недоступны."
    DomainError.NoCandidates -> "По этому маршруту нет подходящих композиций."
    else -> "Не удалось выполнить действие. Повторите попытку."
}
