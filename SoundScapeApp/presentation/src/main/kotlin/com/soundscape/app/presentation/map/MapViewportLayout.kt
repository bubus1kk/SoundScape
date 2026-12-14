package com.soundscape.app.presentation.map

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButtonVariant
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.MapPlace
import com.soundscape.app.core.domain.model.MapPlaceKind
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.home.HomeLayout
import java.util.UUID

@Composable
internal fun MapViewportLayout(
    layout: HomeLayout, details: @Composable () -> Unit, viewport: @Composable (Modifier) -> Unit,
) {
    val spacing = SoundScapeTheme.spacing
    val shape = MaterialTheme.shapes.medium
    when (layout) {
        HomeLayout.Portrait -> viewport(Modifier.fillMaxSize())
        HomeLayout.Tablet -> Column(
            Modifier.fillMaxSize().padding(spacing.space24),
            verticalArrangement = Arrangement.spacedBy(spacing.space20),
        ) {
            viewport(Modifier.weight(MAP_VIEWPORT_WEIGHT).fillMaxWidth().clip(shape))
            Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) { details() }
        }
        HomeLayout.Landscape -> Row(
            Modifier.fillMaxSize().padding(horizontal = spacing.space12, vertical = spacing.space8),
            horizontalArrangement = Arrangement.spacedBy(spacing.space12),
        ) {
            viewport(Modifier.weight(1f).fillMaxSize().clip(shape))
            Box(Modifier.widthIn(max = 246.dp).heightIn(min = 0.dp).verticalScroll(rememberScrollState())) {
                details()
            }
        }
    }
}

@Composable
internal fun AccountMapDetails(
    places: MapPlacesState, actions: MapDeviceActions, music: DiscoveryMusic?,
    edit: ((UUID) -> Unit)?, openPanel: (MapPanel) -> Unit,
) {
    MapWidePlace(places.selected, places.discoveryTrack, actions.playTrack, actions.openPlaylist, music, edit) {
        openPanel(MapPanel.AddPin)
    }
}

@Composable
internal fun MapWidePlace(
    place: MapPlace?, track: Track?, play: ((Track) -> Unit)?, openPlaylist: ((UUID) -> Unit)?,
    music: DiscoveryMusic? = null,
    editPin: ((UUID) -> Unit)? = null,
    addPin: () -> Unit,
) {
    val colors = SoundScapeTheme.colors
    val spacing = SoundScapeTheme.spacing
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.space12)) {
        Text(stringResource(R.string.map_place_music), style = MaterialTheme.typography.titleMedium,
            color = colors.text)
        if (place != null) {
            Text(place.title, style = MaterialTheme.typography.bodyMedium, color = colors.text)
            place.description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.textMuted) }
            if (music != null) DiscoveryMusicNotice(music)
            MapWideMusicAction(place, track, play, openPlaylist)
            if (place.kind == MapPlaceKind.PIN && editPin != null) {
                SoundScapeButton(stringResource(R.string.pin_edit), { editPin(place.id) }, Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.small)
            }
        } else {
            Text(stringResource(R.string.map_place_select_hint), style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted)
        }
        SoundScapeButton(stringResource(R.string.map_new_pin), addPin, Modifier.fillMaxWidth(),
            variant = SoundScapeButtonVariant.Secondary, shape = MaterialTheme.shapes.small)
    }
}

@Composable
private fun MapWideMusicAction(
    place: MapPlace, track: Track?, play: ((Track) -> Unit)?, openPlaylist: ((UUID) -> Unit)?,
) {
    val playlist = place.playlistId
    if (place.kind == MapPlaceKind.CITY && playlist != null && openPlaylist != null) {
        SoundScapeButton(stringResource(R.string.map_card_open), { openPlaylist(playlist) }, Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.small)
    } else if (track != null && play != null) {
        val action = if (track.availability == TrackAvailability.EXTERNAL_ONLY) {
            R.string.map_external
        } else R.string.map_play
        SoundScapeButton(stringResource(action), { play(track) }, Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.small)
    }
}

private const val MAP_VIEWPORT_WEIGHT = 2.75f
