package com.soundscape.app.presentation.media

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.presentation.R
import java.util.UUID

typealias TrackArtworkRenderer = @Composable (UUID, Modifier, Shape) -> Unit

val LocalTrackArtwork = staticCompositionLocalOf<TrackArtworkRenderer> { { _, _, _ -> } }

@Composable
fun TrackArtwork(id: UUID?, modifier: Modifier, shape: Shape = RoundedCornerShape(8.dp)) {
    if (id != null) key(id) { LocalTrackArtwork.current(id, modifier, shape) }
}

@Composable
fun TrackThumbnail(id: UUID?, modifier: Modifier = Modifier) {
    val colors = SoundScapeTheme.colors
    val shape = RoundedCornerShape(8.dp)
    Box(modifier.size(42.dp).background(colors.primarySoft, shape), contentAlignment = Alignment.Center) {
        Icon(painterResource(R.drawable.ic_music), null, Modifier.size(20.dp), colors.primary)
        TrackArtwork(id, Modifier.matchParentSize(), shape)
    }
}
