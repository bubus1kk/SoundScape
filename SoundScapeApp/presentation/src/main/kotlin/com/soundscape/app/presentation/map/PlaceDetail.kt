package com.soundscape.app.presentation.map

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.MapPlace
import com.soundscape.app.core.domain.model.MapPlaceKind
import com.soundscape.app.core.domain.model.SocialKind
import com.soundscape.app.core.domain.model.SocialTarget
import com.soundscape.app.core.domain.model.Track
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.repository.SocialRepository
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.home.HomeLayout
import java.util.UUID
import kotlinx.coroutines.launch

@Composable
internal fun SelectedPlacePage(
    places: MapPlacesState, music: DiscoveryMusic?, actions: MapDeviceActions, model: MapViewModel,
    accountModel: MapAccountViewModel?, session: MapSession, ownLayer: Boolean, close: () -> Unit,
) {
    places.selected?.let { place ->
        key(place.kind, place.id, ownLayer) {
            if (place.kind == MapPlaceKind.PIN) {
                val edit = actions.editOwnPin(ownLayer, session.account)
                val opened = places.openedPin?.takeIf { it.session == session }?.pin
                PinDetail(place, actions, edit, model.social, accountModel, session, ownLayer, opened, close)
            } else {
                PlaceDetail(place, places.discoveryTrack, music, actions, model, session.account, close)
            }
        }
    }
}

@Composable
internal fun PlaceDetail(
    place: MapPlace, track: Track?, music: DiscoveryMusic?, actions: MapDeviceActions,
    model: MapViewModel, account: MapAccount?, close: () -> Unit,
) {
    var related by remember(place.playlistId) { mutableStateOf<List<Track>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(place.playlistId, attempt) {
        failed = false
        val result = model.relatedMusic(place.playlistId)
        related = (result as? DomainResult.Success)?.value
        failed = result is DomainResult.Failure
    }
    val tracks = related.orEmpty().ifEmpty { listOfNotNull(track) }
    val open = actions.openCityPlaylist(place)
    val first = tracks.firstOrNull { it.availability == TrackAvailability.IN_APP }
    val play = actions.playTrack
    PlacePage(place, actions.layout, actions.artwork, close, open, null, actions.shareBase) {
        PlaceButtons(place, first?.let { play?.let { action -> { action(first) } } },
            model.social, account, actions.onSignIn)
        place.description?.takeIf { it.isNotBlank() }?.let { Text(it, color = SoundScapeTheme.colors.textMuted) }
        Text(stringResource(R.string.map_card_music), style = MaterialTheme.typography.titleMedium)
        tracks.forEach { RelatedTrack(it, actions.playTrack) }
        when {
            failed -> TextButton({ attempt++ }) { Text("Не удалось загрузить музыку · Повторить") }
            tracks.isNotEmpty() -> Unit
            music != null && music.result !is DomainResult.Success -> DiscoveryMusicNotice(music)
            related == null && model.playlists != null -> Text(stringResource(R.string.map_card_music_loading))
            open == null -> Text(stringResource(R.string.map_card_no_playlist))
        }
        open?.let { TextButton(it) { Text("Открыть плейлист") } }
    }
}

@Composable
internal fun PlacePage(
    place: MapPlace, layout: HomeLayout, artwork: @Composable (MapPlace, Modifier) -> Unit,
    close: () -> Unit, open: (() -> Unit)?, edit: (() -> Unit)?, shareBase: String,
    body: @Composable () -> Unit,
) {
    BackHandler(onBack = close)
    val tablet = layout == HomeLayout.Tablet
    val colors = SoundScapeTheme.colors
    val city = place.kind == MapPlaceKind.CITY
    Surface(Modifier.fillMaxSize(), color = colors.surface) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            PlaceHeader(place, close, open, edit, shareBase)
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                val height = (maxHeight / 3).coerceIn(108.dp, if (tablet) 360.dp else 260.dp)
                val scroll = rememberScrollState()
                Box(Modifier.fillMaxWidth().height(height + 24.dp).background(colors.surfaceAlt),
                    contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(painterResource(R.drawable.ic_images), null, Modifier.size(36.dp), tint = colors.primary)
                        Text(if (city) "Фото города" else "Фото музыкальной отметки",
                            style = MaterialTheme.typography.labelLarge)
                    }
                    artwork(place, Modifier.matchParentSize())
                }
                val panelHeight = maxHeight
                Column(Modifier.fillMaxWidth().verticalScroll(scroll),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.height(height))
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                        .background(colors.surface), horizontalAlignment = Alignment.CenterHorizontally) {
                        Column(Modifier.widthIn(max = 760.dp).fillMaxWidth()
                            .heightIn(min = panelHeight)
                            .padding(horizontal = if (tablet) 32.dp else 20.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(if (tablet) 20.dp else 12.dp)) {
                            Box(Modifier.align(Alignment.CenterHorizontally).size(40.dp, 4.dp)
                                .background(colors.outline, CircleShape))
                            PlaceTitle(place, edit != null, tablet)
                            body()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaceTitle(place: MapPlace, own: Boolean, tablet: Boolean) {
    val colors = SoundScapeTheme.colors
    val kind = when {
        own -> "Моя музыкальная отметка"
        place.kind == MapPlaceKind.CITY -> stringResource(R.string.map_card_city)
        else -> stringResource(R.string.map_card_pin)
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(kind.uppercase(), style = MaterialTheme.typography.labelSmall, color = colors.textMuted)
        Text(place.title, style = if (tablet) MaterialTheme.typography.headlineMedium
            else MaterialTheme.typography.headlineSmall, color = colors.text)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(painterResource(R.drawable.ic_map_pin), null, Modifier.size(16.dp), tint = colors.textMuted)
            Text("%.4f, %.4f".format(java.util.Locale.ROOT, place.coordinates.latitude, place.coordinates.longitude),
                style = MaterialTheme.typography.bodySmall, color = colors.textMuted)
        }
    }
}

@Composable
private fun PlaceHeader(
    place: MapPlace, close: () -> Unit, open: (() -> Unit)?, edit: (() -> Unit)?, shareBase: String,
) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(close) {
            Icon(painterResource(R.drawable.ic_ss03_chevron_left), stringResource(R.string.map_card_close))
        }
        Text(if (place.kind == MapPlaceKind.CITY) place.title else "Музыкальная отметка",
            Modifier.weight(1f).clearAndSetSemantics {}, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.titleMedium)
        if (edit == null) IconButton({
            val text = place.shareText(shareBase)
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            context.startActivity(Intent.createChooser(send, null))
        }) { Icon(painterResource(R.drawable.ic_share), "Поделиться") }
        Box {
            IconButton({ menu = true }) { Icon(painterResource(R.drawable.ic_ellipsis), "Действия") }
            DropdownMenu(menu, { menu = false }) {
                open?.let { DropdownMenuItem({ Text("Открыть плейлист") }, { menu = false; it() }) }
                edit?.let { DropdownMenuItem({ Text("Изменить отметку") }, { menu = false; it() }) }
                DropdownMenuItem({ Text("Вернуться к карте") }, close)
            }
        }
    }
}

@Composable
internal fun PlaceButtons(
    place: MapPlace, play: (() -> Unit)?, social: SocialRepository?,
    account: MapAccount?, signIn: () -> Unit,
) {
    val colors = SoundScapeTheme.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (place.kind == MapPlaceKind.PIN) {
            PlaceReaction(SocialTarget(SocialKind.PIN_LIKE, place.id), social, account, signIn)
        }
        place.playlistId?.let {
            PlaceReaction(SocialTarget(SocialKind.PLAYLIST_LIKE, it), social, account, signIn)
            PlaceReaction(SocialTarget(SocialKind.SAVED_PLAYLIST, it), social, account, signIn)
        }
        Spacer(Modifier.weight(1f))
        Surface(shape = CircleShape, color = if (play == null) colors.outline else colors.primary) {
            IconButton({ play?.invoke() }, enabled = play != null) {
                Icon(painterResource(R.drawable.ic_play), "Слушать музыку места", tint = colors.onPrimary)
            }
        }
    }
}

@Composable
private fun PlaceReaction(target: SocialTarget, social: SocialRepository?, account: MapAccount?, signIn: () -> Unit) {
    val scope = rememberCoroutineScope()
    var active by remember(target, account) { mutableStateOf<Boolean?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(target, account) {
        if (account != null) active = (social?.read(target) as? DomainResult.Success)?.value?.active
    }
    val bookmark = target.kind == SocialKind.SAVED_PLAYLIST
    val icon = when {
        bookmark && active == true -> R.drawable.ic_ss03_bookmark_check
        bookmark -> R.drawable.ic_ss03_bookmark_plus
        active == true -> R.drawable.ic_ss05_heart_filled
        else -> R.drawable.ic_heart
    }
    Surface(shape = CircleShape, color = SoundScapeTheme.colors.primarySoft) {
        IconButton({
            if (account == null) signIn() else scope.launch {
                busy = true
                val result = if (active == null) social?.read(target) else social?.set(target, active != true)
                failed = result !is DomainResult.Success
                if (result is DomainResult.Success) active = result.value.active
                busy = false
            }
        }, enabled = !busy) {
            Icon(painterResource(icon), if (bookmark) "Сохранить плейлист" else "Нравится",
                tint = SoundScapeTheme.colors.primary)
        }
    }
    if (failed) Text("Ошибка", color = SoundScapeTheme.colors.danger)
}

private suspend fun MapViewModel.relatedMusic(id: UUID?): DomainResult<List<Track>>? {
    if (id == null) return DomainResult.Success(emptyList())
    return when (val result = playlists?.get(id)) {
        is DomainResult.Success -> DomainResult.Success(result.value.items.map { it.track })
        is DomainResult.Failure -> result
        null -> null
    }
}

private fun MapDeviceActions.openCityPlaylist(place: MapPlace): (() -> Unit)? {
    val id = place.playlistId?.takeIf { place.kind == MapPlaceKind.CITY }
    return if (id != null && openPlaylist != null) ({ openPlaylist.invoke(id) }) else null
}

private fun MapPlace.shareText(base: String): String {
    val target = if (kind == MapPlaceKind.PIN) "MUSIC_PIN/$id" else playlistId?.let { "PLAYLIST/$it" }
    return if (target == null || base.isBlank()) title else "$title\n$base/functions/v1/v1-open-share/share/$target"
}
