package com.soundscape.app.presentation.generation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.media.TrackThumbnail
import java.util.UUID

@Composable
internal fun OrderedWorkshopRow(
    trackId: UUID, index: Int, title: String, subtitle: AnnotatedString?, motion: Modifier, handle: Modifier?,
    playing: Boolean, play: (() -> Unit)?, remove: (() -> Unit)?,
) {
    val colors = SoundScapeTheme.colors
    Surface(motion.fillMaxWidth(), shape = MaterialTheme.shapes.small, color = colors.surface) {
        Row(Modifier.padding(start = SoundScapeTheme.spacing.space12).heightIn(min = 58.dp),
            verticalAlignment = Alignment.CenterVertically) {
            TrackThumbnail(trackId, Modifier.padding(end = SoundScapeTheme.spacing.space8))
            Column(Modifier.weight(1f).padding(vertical = SoundScapeTheme.spacing.space8)) {
                val label = if (handle == null) "${index + 1}. $title" else title
                Text(label, style = MaterialTheme.typography.titleSmall)
                if (subtitle != null) {
                    Text(subtitle, color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (handle != null) {
                Box(handle.size(48.dp), contentAlignment = Alignment.Center) {
                    WorkshopIcon(R.drawable.ic_grip_vertical)
                }
            } else {
                if (play != null) IconButton(play) {
                    if (playing) WorkshopIcon(R.drawable.ic_pause, "Пауза: $title")
                    else WorkshopIcon(R.drawable.ic_play, "Слушать: $title")
                }
                if (remove != null) IconButton(remove) { WorkshopIcon(R.drawable.ic_trash_2, "Удалить: $title") }
            }
        }
    }
}
