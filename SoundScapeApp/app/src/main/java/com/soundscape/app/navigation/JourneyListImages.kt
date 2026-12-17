package com.soundscape.app.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.soundscape.app.R
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.MediaImageRequest
import com.soundscape.app.core.domain.model.MediaObjectType
import com.soundscape.app.core.domain.model.MusicJourney
import com.soundscape.app.core.domain.model.Playlist
import com.soundscape.app.presentation.journey.JourneyOwner
import dagger.hilt.android.lifecycle.HiltViewModel
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import javax.inject.Inject
import com.soundscape.app.presentation.R as PresentationR

@HiltViewModel
internal class JourneyListImages @Inject constructor(
    @com.soundscape.app.media.EditorialMediaImages val loader: ImageLoader,
) : ViewModel()

// Lucide arrow-left, 0.468.0.
private val journeyBack = ImageVector.Builder("JourneyBack", 24.dp, 24.dp, 24f, 24f).apply {
    path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
        moveTo(12f, 19f); lineTo(5f, 12f); lineTo(12f, 5f)
        moveTo(5f, 12f); horizontalLineTo(19f)
    }
}.build()

@Composable
internal fun JourneyListFrame(back: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val colors = SoundScapeTheme.colors
    Column(Modifier.fillMaxSize().background(colors.background).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        IconButton(back) { Icon(journeyBack, stringResource(R.string.journeys_back), tint = colors.text) }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.journeys_title), color = colors.text,
                style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text("Твои музыкальные маршруты по городам, местам и настроениям",
                color = colors.textMuted, style = MaterialTheme.typography.bodyLarge)
        }
        content()
    }
}

@Composable
internal fun JourneyListCard(journey: MusicJourney, model: JourneyViewModel, owner: JourneyOwner, open: () -> Unit) {
    val images: JourneyListImages = hiltViewModel()
    val playlist by produceState<Playlist?>(null, journey.playlistId, journey.revision, owner) {
        value = journey.playlistId?.let { model.listPlaylist(owner, it) }
    }
    val colors = SoundScapeTheme.colors
    Surface(onClick = open, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
        color = colors.surface, shadowElevation = 2.dp) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)).background(colors.primarySoft),
                contentAlignment = Alignment.Center) {
                Icon(painterResource(PresentationR.drawable.ic_map_pin), null, tint = colors.primary)
                journey.playlistId?.let { id ->
                    AsyncImage(MediaImageRequest(MediaObjectType.PLAYLIST, id), null, images.loader,
                        Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(journey.title, color = colors.text, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    JourneyCount(PresentationR.drawable.ic_map_pin, journey.stops.size,
                        arrayOf("остановка", "остановки", "остановок"))
                    Text("│", color = colors.outline)
                    JourneyCount(PresentationR.drawable.ic_music, playlist?.items?.size,
                        arrayOf("трек", "трека", "треков"))
                }
            }
            Icon(painterResource(PresentationR.drawable.ic_chevron_right), null,
                Modifier.size(24.dp), tint = colors.textMuted)
        }
    }
}

@Composable
private fun JourneyCount(icon: Int, count: Int?, forms: Array<String>) {
    val colors = SoundScapeTheme.colors
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), null, Modifier.size(16.dp), tint = colors.textMuted)
        val form = when {
            count == null || count % 100 in 11..14 -> forms[2]
            count % 10 == 1 -> forms[0]
            count % 10 in 2..4 -> forms[1]
            else -> forms[2]
        }
        Text("${count ?: "—"} $form", color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
    }
}
