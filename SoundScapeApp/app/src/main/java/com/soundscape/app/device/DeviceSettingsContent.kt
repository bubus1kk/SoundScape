package com.soundscape.app.device

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.soundscape.app.R
import com.soundscape.app.core.domain.model.DeviceAccess
import com.soundscape.app.core.domain.model.DiscoveryPreferences
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeofenceRadius
import com.soundscape.app.core.domain.repository.DiscoveryDeviceAccess
import com.soundscape.app.core.domain.repository.DiscoverySettings
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Exposes device preferences and the current registration outcome to the Settings page. */
@HiltViewModel
internal class DeviceSettingsModel @Inject constructor(
    private val settings: DiscoverySettings,
    access: DiscoveryDeviceAccess,
    private val zones: DeviceZones,
) : ViewModel() {
    val preferences = settings.preferences
    val shakeAccess = access.shakeAccess
    val registrationCount = zones.registrationCount
    private val mutableAction = MutableStateFlow(DeviceSettingsAction.Idle)
    val action = mutableAction.asStateFlow()

    fun change(refresh: Boolean = false, merge: (DiscoveryPreferences) -> DiscoveryPreferences) = perform {
        val result = settings.update(merge(settings.preferences.first()))
        if (result is DomainResult.Success) {
            if (refresh) zones.refreshFromLocation() else zones.reconcile()
        } else result
    }

    fun refresh() = perform { zones.refreshFromLocation() }

    private fun perform(operation: suspend () -> DomainResult<Unit>) {
        if (mutableAction.value == DeviceSettingsAction.Working) return
        mutableAction.value = DeviceSettingsAction.Working
        viewModelScope.launch {
            mutableAction.value = if (operation() is DomainResult.Success) DeviceSettingsAction.Idle
                else DeviceSettingsAction.Failed
        }
    }
}

internal enum class DeviceSettingsAction { Idle, Working, Failed }

/** Opens the existing Device settings destination with persistent hardware controls. */
@Composable
internal fun DeviceSettingsContent() {
    val model: DeviceSettingsModel = hiltViewModel()
    val preferences by model.preferences.collectAsStateWithLifecycle(initialValue = null)
    val shake by model.shakeAccess.collectAsStateWithLifecycle(DeviceAccess.UNAVAILABLE)
    val count by model.registrationCount.collectAsStateWithLifecycle()
    val action by model.action.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var accessVersion by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(context) {
        accessVersion++
        onPauseOrDispose {}
    }

    val access = remember(context, accessVersion) { readSettingsAccess(context) }
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        preferences?.let { current ->
            val enabled = action != DeviceSettingsAction.Working
            DeviceToggle(R.string.device_shake, current.shakeEnabled, enabled) { value ->
                model.change { it.copy(shakeEnabled = value) }
            }
            if (shake == DeviceAccess.UNAVAILABLE) Text(stringResource(R.string.device_sensor_missing))
            DeviceToggle(R.string.device_haptics, current.hapticsEnabled, enabled) { value ->
                model.change { it.copy(hapticsEnabled = value) }
            }
            DeviceZoneControls(current, access, count, enabled, model) { accessVersion++ }
            if (action == DeviceSettingsAction.Failed) {
                Text(stringResource(R.string.device_geo_failed), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

private data class ZoneSettingsAccess(
    val available: Boolean,
    val missing: DevicePermission?,
    val notificationsEnabled: Boolean,
)

private fun readSettingsAccess(context: Context): ZoneSettingsAccess {
    val firstMissing = listOf(DevicePermission.Precise, DevicePermission.Background, DevicePermission.Notifications)
        .firstOrNull { !it.granted(context) }
    return ZoneSettingsAccess(context.hasLocationServices(), firstMissing, context.canNotifyPlaces())
}

@Composable
private fun DeviceZoneControls(
    current: DiscoveryPreferences, access: ZoneSettingsAccess, count: Int, enabled: Boolean,
    model: DeviceSettingsModel, onAccessChanged: () -> Unit,
) {
    val context = LocalContext.current
    DeviceToggle(R.string.device_geofences, current.geofencingEnabled, enabled) { value ->
        model.change(refresh = value && access.missing == null && access.notificationsEnabled && access.available) {
            it.copy(geofencingEnabled = value)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GeofenceRadius.entries.forEach { radius ->
            FilterChip(
                selected = current.geofenceRadius == radius,
                enabled = enabled,
                onClick = { model.change { it.copy(geofenceRadius = radius) } },
                label = { Text(stringResource(R.string.device_radius, radius.meters)) },
            )
        }
    }
    if (!current.geofencingEnabled) return

    DevicePermissionGate(onGranted = {
        onAccessChanged()
        if (context.canMonitorPlaces()) model.refresh()
    }, onDenied = { onAccessChanged() }) { request, dialog ->
        when {
            !access.available -> Text(stringResource(R.string.device_geo_unavailable))
            access.missing != null -> {
                Text(stringResource(R.string.device_geo_permissions_pending))
                TextButton(enabled = enabled && !dialog, onClick = { request(access.missing) }) {
                    Text(stringResource(R.string.device_geo_enable))
                }
            }
            !access.notificationsEnabled -> {
                Text(stringResource(R.string.device_geo_notifications_off))
                TextButton(onClick = { runCatching { context.startActivity(context.appDeviceSettings()) } }) {
                    Text(stringResource(R.string.device_permission_settings))
                }
            }
            else -> {
                Text(if (count > 0) stringResource(R.string.device_geo_active, count)
                    else stringResource(R.string.device_geo_inactive))
                TextButton(enabled = enabled, onClick = model::refresh) {
                    Text(stringResource(R.string.device_geo_refresh))
                }
            }
        }
    }
}

@Composable
private fun DeviceToggle(label: Int, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val name = stringResource(label)
        Text(name, Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            enabled = enabled,
            modifier = Modifier.semantics { contentDescription = name },
        )
    }
}
