package com.soundscape.app.presentation.map

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MapPlace
import com.soundscape.app.core.domain.model.MusicPin
import com.soundscape.app.core.domain.repository.SocialRepository
import com.soundscape.app.presentation.R
import java.util.UUID

@Composable
internal fun PinDetail(
    place: MapPlace, actions: MapDeviceActions, editPin: ((UUID) -> Unit)?, social: SocialRepository?,
    model: MapAccountViewModel?, session: MapSession, own: Boolean, opened: MusicPin?, close: () -> Unit,
) {
    var attempt by remember { mutableIntStateOf(0) }
    val result by produceState<DomainResult<PinMusic>?>(null, model, opened, attempt, actions.pinRefresh) {
        value = null
        val prefetched = opened.takeIf { attempt == 0 && actions.pinRefresh == 0 }
        value = model?.pinMusic(session, place.id, own, prefetched)
            ?: DomainResult.Failure(DomainError.Unexpected)
    }
    val music = (result as? DomainResult.Success)?.value
    val first = music?.tracks?.firstOrNull()
    val play = actions.playPinTrack
    val edit = editPin?.let { { it(place.id) } }
    PlacePage(place, actions.layout, actions.artwork, close, null, edit, actions.shareBase) {
        PlaceButtons(place, first?.let { play?.let { action -> { action(first) } } },
            social, session.account, actions.onSignIn)
        place.description?.takeIf { it.isNotBlank() }?.let { Text(it, color = SoundScapeTheme.colors.textMuted) }
        Text(stringResource(R.string.map_card_music), style = MaterialTheme.typography.titleMedium)
        music?.tracks?.forEach { track ->
            RelatedTrack(track, play?.let { { it(track) } })
        }
        PinMusicNotice(result) { attempt++ }
        edit?.let { TextButton(it) { Text(stringResource(R.string.pin_edit)) } }
    }
}

@Composable
private fun PinMusicNotice(result: DomainResult<PinMusic>?, retry: () -> Unit) {
    when (result) {
        null -> Text(stringResource(R.string.map_card_music_loading))
        is DomainResult.Failure -> TextButton(retry) { Text(stringResource(R.string.map_pin_music_retry)) }
        is DomainResult.Success -> when {
            result.value.missing > 0 -> TextButton(retry) {
                Text(stringResource(R.string.map_pin_music_partial, result.value.missing))
            }
            result.value.tracks.isEmpty() -> Text(stringResource(R.string.map_pin_music_empty))
        }
    }
}
