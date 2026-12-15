package com.soundscape.app.navigation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.soundscape.app.R
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.ArtistCredit
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.presentation.media.OpenTrackArtists
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull

private data class ArtistRequest(val track: UUID, val credits: List<ArtistCredit>)

@Composable
internal fun rememberArtistNavigation(
    controller: NavHostController,
    offline: Flow<Boolean>?,
    loader: @Composable () -> (suspend (UUID) -> DomainResult<List<ArtistCredit>>) = {
        hiltViewModel<ArtistTracksViewModel>()::credits
    },
): OpenTrackArtists {
    // Capture the source entry, not a live delegate that changes underneath a pending lookup.
    val entry = controller.currentBackStackEntryAsState().value
    var request by remember(entry) { mutableStateOf<ArtistRequest?>(null) }
    request?.let { pending ->
        key(pending) {
            val load = if (pending.credits.isEmpty()) loader() else null
            var choices by remember { mutableStateOf<List<ArtistCredit>?>(null) }
            val select: (ArtistCredit) -> Unit = { artist ->
                if (request == pending && controller.currentBackStackEntry == entry) {
                    request = null
                    controller.openArtist(artist.id, artist.name)
                }
            }
            LaunchedEffect(Unit) {
                val credits = when {
                    load == null -> pending.credits
                    offline?.firstOrNull() == true -> emptyList()
                    else -> (load(pending.track) as? DomainResult.Success)?.value.orEmpty()
                }
                val only = credits.singleOrNull()
                if (only?.id != null) select(only) else choices = credits
            }
            choices?.let { ArtistChoice(it, select) { request = null } }
        }
    }
    return remember(controller, entry) {
        { id, credits ->
            if (entry != null && controller.currentBackStackEntry == entry) request = ArtistRequest(id, credits)
        }
    }
}

@Composable
private fun ArtistChoice(credits: List<ArtistCredit>, select: (ArtistCredit) -> Unit, close: () -> Unit) {
    val colors = SoundScapeTheme.colors
    val available = credits.any { it.id != null }
    AlertDialog(
        onDismissRequest = close,
        containerColor = colors.surface,
        titleContentColor = colors.text,
        textContentColor = colors.text,
        title = if (available) { { Text(stringResource(R.string.artist_choice_title)) } } else null,
        text = {
            if (!available) {
                Text(stringResource(R.string.artist_page_unavailable))
            } else {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    credits.forEachIndexed { index, credit ->
                        TextButton({ select(credit) }, Modifier.fillMaxWidth(), enabled = credit.id != null) {
                            Text("${index + 1}. ${credit.name}")
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text(stringResource(R.string.artist_choice_close)) } },
    )
}
