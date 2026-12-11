package com.soundscape.app.presentation.map

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.presentation.R

enum class MapPermissionState(
    @StringRes internal val title: Int,
    @StringRes internal val message: Int,
    @StringRes internal val detail: Int,
    @StringRes internal val action: Int,
) {
    Explain(R.string.map_nearby, R.string.map_permission_explain_message,
        R.string.map_permission_explain_detail, R.string.map_permission_proceed),
    Denied(R.string.map_permission_denied_title, R.string.map_permission_denied_message,
        R.string.map_permission_denied_detail, R.string.map_permission_return),
    Settings(R.string.map_permission_settings_title, R.string.map_permission_denied_message,
        R.string.map_permission_settings_detail, R.string.map_permission_open_settings),
}

@Composable
fun MapPermissionSheet(state: MapPermissionState, close: () -> Unit, proceed: () -> Unit) {
    val colors = SoundScapeTheme.colors
    val spacing = SoundScapeTheme.spacing
    MapSheet(state.title, close) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.SpaceEvenly,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(spacing.space12),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ic_locate_fixed), null, Modifier.size(28.dp), tint = colors.primary)
                Text(stringResource(state.message), style = MaterialTheme.typography.bodyMedium, color = colors.text)
            }
            Text(stringResource(state.detail), style = MaterialTheme.typography.bodyMedium, color = colors.textMuted)
            if (state == MapPermissionState.Explain) {
                Text(
                    stringResource(R.string.map_permission_android_request),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted,
                )
            }
        }
        SoundScapeButton(
            stringResource(state.action), proceed, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small,
        )
    }
}
