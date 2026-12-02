package com.soundscape.app.core.data.offline

import com.soundscape.app.core.data.requiredPoint
import com.soundscape.app.core.domain.model.DiaryInput
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.JourneyInput
import com.soundscape.app.core.domain.model.JourneyStop
import com.soundscape.app.core.domain.model.JourneyStopKind
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.domain.model.MusicPinInput
import com.soundscape.app.core.domain.model.OfflineEdit
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.ShareKind
import com.soundscape.app.core.domain.model.Visibility
import java.time.LocalDate
import java.util.UUID
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private val contentJson = Json { ignoreUnknownKeys = true }

/** Versioned local payload with names independent of domain and transport class names. */
@Serializable
internal sealed interface LocalContentPayload {
    val kind: ShareKind

    @Serializable
    @SerialName("playlist")
    data class Playlist(
        val title: String,
        val visibility: String,
        val tracks: List<String>,
        val description: String? = null,
        val cover: String? = null,
        val genres: List<Int> = emptyList(),
        val tags: List<Int> = emptyList(),
    ) : LocalContentPayload {
        override val kind get() = ShareKind.PLAYLIST
        fun input() = PlaylistInput(title, Visibility.valueOf(visibility), tracks.uuids(),
            description, cover, genres, tags)
    }

    @Serializable
    @SerialName("pin")
    data class Pin(
        val title: String,
        val point: Point?,
        val tracks: List<String>,
        val visibility: String,
        val photos: List<String>,
        val description: String?,
        val visitDate: String?,
    ) : LocalContentPayload {
        override val kind get() = ShareKind.MUSIC_PIN
        fun draft() = LocalContentInput.Pin(title, point?.domain(), tracks.uuids(), Visibility.valueOf(visibility),
            photos.map(::MediaReference), description, visitDate?.let(LocalDate::parse))
        fun input() = MusicPinInput(title, checkNotNull(point).domain(), tracks.uuids(), Visibility.valueOf(visibility),
            photos.map(::MediaReference), description, visitDate?.let(LocalDate::parse))
    }

    @Serializable
    @SerialName("diary")
    data class Diary(
        val title: String,
        val date: String,
        val tracks: List<String>,
        val visibility: String?,
        val photos: List<String>,
        val location: String?,
        val point: Point?,
        val pin: String?,
        val body: String?,
    ) : LocalContentPayload {
        override val kind get() = ShareKind.TRAVEL_EVENT
        fun input() = DiaryInput(title, LocalDate.parse(date), tracks.uuids(), visibility?.let(Visibility::valueOf),
            photos.map(::MediaReference), location, point?.domain(), pin?.let(UUID::fromString), body)
    }

    @Serializable
    @SerialName("journey")
    data class Journey(val title: String, val visibility: String, val stops: List<Stop>, val playlist: String?) :
        LocalContentPayload {
        override val kind get() = ShareKind.JOURNEY
        fun input() = JourneyInput(title, Visibility.valueOf(visibility), stops.map { it.domain() },
            playlist?.let(UUID::fromString))
    }

    @Serializable
    @SerialName("delete")
    data class Delete(val target: String) : LocalContentPayload {
        override val kind get() = ShareKind.valueOf(target)
    }
}

@Serializable
internal data class Point(val latitude: Double, val longitude: Double) {
    fun domain() = requiredPoint(latitude, longitude)
}

@Serializable
internal data class Stop(val id: String, val kind: String) {
    fun domain() = JourneyStop(UUID.fromString(id), JourneyStopKind.valueOf(kind))
}

internal fun LocalContentPayload.encode(): String = contentJson.encodeToString(this)
internal fun String.decodeLocalPayload(): LocalContentPayload = contentJson.decodeFromString(this)

internal fun LocalContentInput.payload(): LocalContentPayload = when (this) {
    is LocalContentInput.Playlist -> input.payload()
    is LocalContentInput.Journey -> input.payload()
    is LocalContentInput.Pin -> LocalContentPayload.Pin(title, coordinates?.local(), trackIds.strings(),
        visibility.name, photos.localPaths(), description, visitDate?.toString())
}

internal fun OfflineEdit.payload(): LocalContentPayload = when (this) {
    is OfflineEdit.Playlist -> input.payload()
    is OfflineEdit.Journey -> input.payload()
    is OfflineEdit.Pin -> LocalContentPayload.Pin(input.title, input.coordinates.local(), input.trackIds.strings(),
        input.visibility.name, input.photos.localPaths(), input.description, input.visitDate?.toString())
    is OfflineEdit.Diary -> LocalContentPayload.Diary(input.title, input.date.toString(), input.trackIds.strings(),
        input.visibility?.name, input.photos.localPaths(), input.locationName, input.coordinates?.local(),
        input.musicPinId?.toString(), input.body)
    is OfflineEdit.Delete -> LocalContentPayload.Delete(kind.name)
}

internal fun LocalContentPayload.toEdit(): OfflineEdit = when (this) {
    is LocalContentPayload.Playlist -> OfflineEdit.Playlist(input())
    is LocalContentPayload.Journey -> OfflineEdit.Journey(input())
    is LocalContentPayload.Pin -> OfflineEdit.Pin(input())
    is LocalContentPayload.Diary -> OfflineEdit.Diary(input())
    is LocalContentPayload.Delete -> OfflineEdit.Delete(kind)
}

internal fun LocalContentPayload.toDraft(): LocalContentInput = when (this) {
    is LocalContentPayload.Playlist -> LocalContentInput.Playlist(input())
    is LocalContentPayload.Journey -> LocalContentInput.Journey(input())
    is LocalContentPayload.Pin -> draft()
    else -> error("Unsupported draft type")
}

private fun PlaylistInput.payload() = LocalContentPayload.Playlist(title, visibility.name, trackIds.strings(),
    description, coverPath?.let(::localPath), genreIds, tagIds)
private fun JourneyInput.payload() = LocalContentPayload.Journey(title, visibility.name,
    stops.map { Stop(it.id.toString(), it.kind.name) }, playlistId?.toString())
private fun GeoPoint.local() = Point(latitude, longitude)
private fun List<UUID>.strings() = map(UUID::toString)
private fun List<String>.uuids() = map(UUID::fromString)
