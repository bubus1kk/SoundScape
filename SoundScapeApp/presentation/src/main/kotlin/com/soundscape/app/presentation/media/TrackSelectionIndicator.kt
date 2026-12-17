package com.soundscape.app.presentation.media

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.presentation.R

@Composable
fun TrackSelectionIndicator(selected: Boolean, label: String? = null) {
    val colors = SoundScapeTheme.colors
    Surface(Modifier.size(24.dp), shape = CircleShape,
        color = if (selected) colors.primary else androidx.compose.ui.graphics.Color.Transparent,
        border = BorderStroke(1.dp, if (selected) colors.primary else colors.outline)) {
        Box(contentAlignment = Alignment.Center) {
            if (selected) Icon(painterResource(R.drawable.ic_ss04_check), label,
                Modifier.size(14.dp), tint = colors.onPrimary)
        }
    }
}
