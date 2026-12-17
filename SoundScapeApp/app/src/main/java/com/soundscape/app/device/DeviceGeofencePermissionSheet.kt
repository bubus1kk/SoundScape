@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@file:Suppress("MagicNumber")

package com.soundscape.app.device

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soundscape.app.R
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButton
import com.soundscape.app.core.designsystem.ui.components.SoundScapeButtonVariant
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.presentation.R as PresentationR

@Composable
internal fun DeviceGeofencePermissionSheet(
    permission: DevicePermission, settings: Boolean, close: () -> Unit, proceed: () -> Unit,
) {
    val colors = SoundScapeTheme.colors
    ModalBottomSheet(
        onDismissRequest = close,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        containerColor = colors.surface,
        scrimColor = colors.textMuted.copy(alpha = .48f),
        dragHandle = {
            Box(
                Modifier.padding(vertical = 12.dp).size(37.dp, 4.dp)
                    .background(colors.outline, RoundedCornerShape(3.dp)),
            )
        },
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                stringResource(R.string.device_geofences), color = colors.text,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 19.sp, lineHeight = 27.sp),
            )
            Box(Modifier.heightIn(min = 119.dp), contentAlignment = Alignment.CenterStart) {
                Text(
                    permissionCopy(permission, settings), color = colors.textMuted,
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                )
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 62.dp).background(colors.primarySoft, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(PresentationR.drawable.ic_shield_check), null, Modifier.size(21.dp), colors.primary,
                )
                DeviceCaption(stringResource(R.string.device_zones_reassurance), Modifier.weight(1f))
            }
            SoundScapeButton(
                stringResource(
                    if (settings) R.string.device_permission_settings else R.string.device_zones_continue,
                ),
                proceed, Modifier.fillMaxWidth().heightIn(min = 48.dp),
                compact = true, shape = RoundedCornerShape(12.dp),
            )
            SoundScapeButton(
                stringResource(R.string.device_zones_later), close, Modifier.fillMaxWidth().heightIn(min = 48.dp),
                SoundScapeButtonVariant.Outlined,
                compact = true, shape = RoundedCornerShape(12.dp),
            )
        }
    }
}

@Composable
private fun permissionCopy(permission: DevicePermission, settings: Boolean): String = when {
    permission == DevicePermission.Background && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> stringResource(
        R.string.device_permission_background_option,
        LocalContext.current.packageManager.backgroundPermissionOptionLabel,
    )
    settings -> stringResource(R.string.device_permission_manually, stringResource(permission.explanation))
    permission == DevicePermission.Precise -> stringResource(R.string.device_zones_explanation)
    else -> stringResource(permission.explanation)
}
