package com.soundscape.app.presentation.map

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.presentation.R

internal enum class DiscoveryNotice(
    @StringRes val title: Int,
    @StringRes val description: Int,
    @DrawableRes val icon: Int,
    val top: Int = 75,
) {
    LocationUnavailable(R.string.map_location_notice_title, R.string.map_location_notice_description,
        R.drawable.ic_locate_off),
    LocationDisabled(R.string.map_location_notice_title, R.string.map_location_disabled_description,
        R.drawable.ic_locate_off),
    NearbyEmpty(R.string.map_nearby_empty_title, R.string.map_nearby_empty_description,
        R.drawable.ic_map_pin_off, top = 64),
    RandomFailed(R.string.map_random_failed_title, R.string.map_random_failed_description, R.drawable.ic_alert),
    RandomEmpty(R.string.map_random, R.string.map_random_empty, R.drawable.ic_map_pin_off),
    PlaceUnavailable(R.string.map_title, R.string.map_discovery_unavailable, R.drawable.ic_alert),
}

internal fun discoveryNotice(
    nearby: NearbyPlaces, random: RandomPlace, locationEnabled: () -> Boolean,
): DiscoveryNotice? = when (nearby) {
    is NearbyPlaces.Results -> DiscoveryNotice.NearbyEmpty.takeIf { nearby.places.isEmpty() }
    is NearbyPlaces.Failed -> when (nearby.error) {
        DomainError.LocationUnavailable, DomainError.Timeout -> if (locationEnabled()) {
            DiscoveryNotice.LocationUnavailable
        } else {
            DiscoveryNotice.LocationDisabled
        }
        else -> null
    }
    NearbyPlaces.Loading -> null
    NearbyPlaces.Idle -> when (random) {
        RandomPlace.Failed -> DiscoveryNotice.RandomFailed
        RandomPlace.Empty -> DiscoveryNotice.RandomEmpty
        RandomPlace.PlaceUnavailable -> DiscoveryNotice.PlaceUnavailable
        else -> null
    }
}

/** Markers alone do not interrupt Shake. */
internal val NearbyPlaces.blocksShake: Boolean
    get() = this == NearbyPlaces.Loading ||
        this is NearbyPlaces.Failed && discoveryNotice(this, RandomPlace.Idle) { true } == null

@Composable
internal fun BoxScope.MapDiscoveryNotice(notice: DiscoveryNotice) {
    MapNotice(
        notice.title, notice.icon,
        Modifier.align(Alignment.TopStart).padding(start = 12.dp, end = 72.dp, top = notice.top.dp),
        notice.description,
        compact = notice == DiscoveryNotice.NearbyEmpty,
    )
}
