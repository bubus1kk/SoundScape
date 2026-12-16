package com.soundscape.app.core.domain.model

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

enum class JourneyRouteStatus { READY, NEEDS_EDIT }

data class JourneyRoute(
    val totalDuration: Duration = Duration.ZERO,
    val inAppDuration: Duration = Duration.ZERO,
    val status: JourneyRouteStatus = JourneyRouteStatus.NEEDS_EDIT,
    val canGenerate: Boolean = false,
) {
    companion object {
        fun fromMilliseconds(total: Long, inApp: Long, status: JourneyRouteStatus, canGenerate: Boolean): JourneyRoute {
            require(total >= 0 && inApp in 0..total)
            return JourneyRoute(total.milliseconds, inApp.milliseconds, status, canGenerate)
        }
    }
}

data class JourneyStopContext(val stop: JourneyStop, val publiclyAccessible: Boolean)

fun journeyRoutePreview(stops: List<JourneyStopContext>, playlistTracks: List<Track> = emptyList()): JourneyRoute {
    val total = playlistTracks.fold(Duration.ZERO) { sum, track -> sum + track.duration }
    val inApp = playlistTracks.filter { it.availability == TrackAvailability.IN_APP }
        .fold(Duration.ZERO) { sum, track -> sum + track.duration }
    val ready = stops.map { it.stop }.distinct().size >= MIN_JOURNEY_STOPS
    val canGenerate = ready && stops.all { it.publiclyAccessible }
    val status = if (ready) JourneyRouteStatus.READY else JourneyRouteStatus.NEEDS_EDIT
    return JourneyRoute(total, inApp, status, canGenerate)
}
