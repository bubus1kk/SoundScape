@file:Suppress("MagicNumber")

package com.soundscape.app.device

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soundscape.app.R
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.domain.model.DiscoveryPreferences
import com.soundscape.app.core.domain.model.GeofenceRadius
import com.soundscape.app.presentation.R as PresentationR

@Composable
internal fun DeviceGestureSection(
    current: DiscoveryPreferences, sensorMissing: Boolean, enabled: Boolean, model: DeviceSettingsModel,
) {
    val colors = SoundScapeTheme.colors
    DeviceHeading(R.string.device_gestures)
    Spacer(Modifier.height(14.dp))
    Column(Modifier.fillMaxWidth().background(colors.surface)) {
        DeviceFeatureRow(
            PresentationR.drawable.ic_smartphone, R.string.device_shake_label,
            stringResource(R.string.device_shake_hint), 82.dp, current.shakeEnabled, enabled,
        ) { value -> model.change { it.copy(shakeEnabled = value) } }
        HorizontalDivider(Modifier.padding(start = 66.dp, end = 17.dp), color = colors.surfaceAlt)
        DeviceFeatureRow(
            PresentationR.drawable.ic_vibrate, R.string.device_haptics,
            stringResource(R.string.device_haptics_hint), 81.dp, current.hapticsEnabled, enabled,
        ) { value -> model.change { it.copy(hapticsEnabled = value) } }
    }
    if (sensorMissing) {
        Spacer(Modifier.height(8.dp))
        DeviceSettingsNotice(R.string.device_sensor_title, R.string.device_sensor_missing)
    }
    DeviceCaption(stringResource(R.string.device_shake_note), Modifier.padding(top = 15.dp, bottom = 7.dp))
}

@Composable
internal fun DeviceNearbySection(
    checked: Boolean, summary: String, enabled: Boolean, onToggle: (Boolean) -> Unit,
    details: @Composable ColumnScope.() -> Unit,
) {
    DeviceHeading(R.string.device_geofences)
    Spacer(Modifier.height(13.dp))
    Column(
        Modifier.fillMaxWidth().heightIn(min = if (checked) 207.dp else 148.dp)
            .background(SoundScapeTheme.colors.surface, RoundedCornerShape(15.dp)),
    ) {
        DeviceFeatureRow(
            PresentationR.drawable.ic_map_pinned, R.string.device_zones_label, summary,
            72.dp, checked, enabled, onToggle,
        )
        Column(
            Modifier.padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!checked) Spacer(Modifier.height(4.dp))
            details()
        }
    }
}

@Composable
internal fun DevicePlaybackSection() {
    DeviceHeading(R.string.device_playback)
    Spacer(Modifier.height(12.dp))
    Box(Modifier.fillMaxWidth().background(SoundScapeTheme.colors.surface, RoundedCornerShape(15.dp))) {
        DeviceFeatureRow(
            PresentationR.drawable.ic_headphones, R.string.device_headset, stringResource(R.string.device_headset_hint),
            79.dp,
        )
    }
    DeviceCaption(
        stringResource(PresentationR.string.settings_device_note), Modifier.padding(top = 21.dp, bottom = 12.dp),
    )
}

@Composable
private fun DeviceFeatureRow(
    icon: Int, title: Int, detail: String, minHeight: Dp,
    checked: Boolean = false, enabled: Boolean = true, onChange: ((Boolean) -> Unit)? = null,
) {
    val colors = SoundScapeTheme.colors
    val interaction = if (onChange == null) Modifier else Modifier.toggleable(
        value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange,
    )
    Row(
        Modifier.fillMaxWidth().heightIn(min = minHeight).then(interaction)
            .padding(start = 13.dp, end = 21.dp, top = 9.dp, bottom = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(42.dp).background(colors.surfaceAlt, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(icon), null, Modifier.size(21.dp), tint = colors.primary)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(title), color = colors.text,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
            )
            DeviceCaption(detail, Modifier)
        }
        if (onChange != null) DeviceSwitchMark(checked)
    }
}

@Composable
private fun DeviceSwitchMark(checked: Boolean) {
    val colors = SoundScapeTheme.colors
    Box(
        Modifier.size(width = 43.dp, height = 25.dp)
            .background(if (checked) colors.primary else colors.outline, CircleShape).padding(3.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(Modifier.size(19.dp).background(if (checked) colors.onPrimary else colors.surface, CircleShape))
    }
}

@Composable
internal fun DeviceRadiusPicker(selected: GeofenceRadius, enabled: Boolean, onSelect: (GeofenceRadius) -> Unit) {
    val colors = SoundScapeTheme.colors
    Text(
        stringResource(R.string.device_radius_title), color = colors.text, style = MaterialTheme.typography.labelMedium,
    )
    Row(
        Modifier.fillMaxWidth().selectableGroup().background(colors.surfaceAlt, RoundedCornerShape(13.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        GeofenceRadius.entries.forEach { radius ->
            val active = selected == radius
            val shape = RoundedCornerShape(10.dp)
            Box(
                Modifier.weight(1f).heightIn(min = 35.dp)
                    .background(if (active) colors.surface else colors.surfaceAlt, shape)
                    .selectable(active, enabled, Role.RadioButton) { onSelect(radius) }
                    .padding(4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(R.string.device_radius, radius.meters), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelMedium, color = if (active) colors.primary else colors.text,
                )
            }
        }
    }
}

@Composable
internal fun DeviceSettingsNotice(title: Int, message: Int) {
    val colors = SoundScapeTheme.colors
    Column(
        Modifier.fillMaxWidth().background(colors.primarySoft, RoundedCornerShape(12.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(stringResource(title), style = MaterialTheme.typography.labelLarge, color = colors.onPrimarySoft)
        DeviceCaption(stringResource(message), Modifier)
    }
}

@Composable
private fun DeviceHeading(label: Int) {
    Text(
        stringResource(label), Modifier.semantics { heading() }, color = SoundScapeTheme.colors.text,
        style = MaterialTheme.typography.titleMedium.copy(lineHeight = 25.sp),
    )
}

@Composable
internal fun DeviceCaption(text: String, modifier: Modifier) {
    Text(
        text, modifier, color = SoundScapeTheme.colors.textMuted,
        style = MaterialTheme.typography.bodySmall.copy(
            fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Normal,
        ),
    )
}
