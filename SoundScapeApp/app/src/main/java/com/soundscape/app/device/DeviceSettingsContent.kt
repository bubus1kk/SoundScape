package com.soundscape.app.device

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.soundscape.app.core.domain.model.DeviceAccess
import com.soundscape.app.core.domain.model.DiscoveryPreferences
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.repository.DiscoveryDeviceAccess
import com.soundscape.app.core.domain.repository.DiscoverySettings
import com.soundscape.app.R
import com.soundscape.app.presentation.settings.DeviceSettingsLoading
import com.soundscape.app.presentation.haptics.HapticEffect
import com.soundscape.app.presentation.haptics.HapticFeedbackController
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Exposes device preferences and the current registration outcome to the Settings page. */
@HiltViewModel
internal class DeviceSettingsModel @Inject constructor(
    private val settings: DiscoverySettings,
    access: DiscoveryDeviceAccess,
    private val zones: DeviceZones,
    private val haptics: HapticFeedbackController,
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

    fun setHaptics(enabled: Boolean) = perform { saveHaptics(settings, haptics, enabled) }

    private fun perform(operation: suspend () -> DomainResult<Unit>) {
        if (mutableAction.value == DeviceSettingsAction.Working) return
        mutableAction.value = DeviceSettingsAction.Working
        viewModelScope.launch {
            mutableAction.value = if (operation() is DomainResult.Success) DeviceSettingsAction.Idle
                else DeviceSettingsAction.Failed
        }
    }
}

internal suspend fun saveHaptics(
    settings: DiscoverySettings, haptics: HapticFeedbackController, enabled: Boolean,
): DomainResult<Unit> {
    return when (val result = settings.setHapticsEnabled(enabled)) {
        is DomainResult.Success -> {
            if (enabled && result.value) haptics.play(HapticEffect.Light)
            DomainResult.Success(Unit)
        }
        is DomainResult.Failure -> result
    }
}

internal enum class DeviceSettingsAction { Idle, Working, Failed }

@Composable
internal fun DeviceSettingsContent() {
    val model: DeviceSettingsModel = hiltViewModel()
    val preferences by model.preferences.collectAsStateWithLifecycle(initialValue = null)
    val shake by model.shakeAccess.collectAsStateWithLifecycle(initialValue = null)
    val count by model.registrationCount.collectAsStateWithLifecycle()
    val action by model.action.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var accessVersion by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(context) {
        accessVersion++
        onPauseOrDispose {}
    }

    val access = remember(context, accessVersion) { readSettingsAccess(context) }
    val current = preferences
    if (current == null) {
        DeviceSettingsLoading()
        return
    }
    val enabled = action != DeviceSettingsAction.Working
    Column {
        if (action == DeviceSettingsAction.Failed) {
            DeviceSettingsNotice(R.string.device_service_problem, R.string.device_geo_failed)
            Spacer(Modifier.height(16.dp))
        }
        DeviceGestureSection(current, shake == DeviceAccess.UNAVAILABLE, enabled, model)
        Spacer(Modifier.height(12.dp))
        DeviceZoneControls(current, access, count, enabled, model) { accessVersion++ }
        Spacer(Modifier.height(22.dp))
        DevicePlaybackSection()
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
    val summary = when {
        !current.geofencingEnabled -> stringResource(R.string.device_zones_default)
        count > 0 -> stringResource(R.string.device_geo_active, count)
        else -> stringResource(R.string.device_zones_pending)
    }
    DeviceNearbySection(current.geofencingEnabled, summary, enabled, onToggle = { value ->
        model.change(refresh = value && access.missing == null && access.notificationsEnabled && access.available) {
            it.copy(geofencingEnabled = value)
        }
    }) {
        if (!current.geofencingEnabled) {
            DeviceCaption(stringResource(R.string.device_zones_hint), Modifier)
        } else {
            DeviceRadiusPicker(current.geofenceRadius, enabled) { radius ->
                model.change { it.copy(geofenceRadius = radius) }
            }
            DeviceCaption(stringResource(R.string.device_zones_active_hint), Modifier)
            DevicePermissionGate(onGranted = {
                onAccessChanged()
                if (context.canMonitorPlaces()) model.refresh()
            }, onDenied = { onAccessChanged() }, devicePanel = ::DeviceGeofencePermissionSheet) { request, dialog ->
                DeviceZoneAccess(access, enabled && !dialog, request, model::refresh)
            }
        }
    }
}

@Composable
private fun DeviceZoneAccess(
    access: ZoneSettingsAccess, enabled: Boolean, request: (DevicePermission) -> Unit, refresh: () -> Unit,
) {
    val context = LocalContext.current
    val missing = access.missing
    when {
        !access.available -> DeviceCaption(stringResource(R.string.device_geo_unavailable), Modifier)
        missing != null -> {
            val notice = when (missing) {
                DevicePermission.Background -> R.string.device_zones_no_background
                DevicePermission.Notifications -> R.string.device_geo_notifications_off
                else -> when (deviceSettingsDenial(context, missing)) {
                    DeviceSettingsDenial.Denied -> R.string.device_zones_location_denied
                    DeviceSettingsDenial.Settings -> R.string.device_zones_location_settings
                    null -> R.string.device_geo_permissions_pending
                }
            }
            DeviceCaption(stringResource(notice), Modifier)
            val actionLabel = if (deviceSettingsDenial(context, missing) == DeviceSettingsDenial.Settings) {
                R.string.device_permission_settings
            } else R.string.device_geo_enable
            TextButton(enabled = enabled, onClick = { request(missing) }) { Text(stringResource(actionLabel)) }
        }
        !access.notificationsEnabled -> {
            DeviceCaption(stringResource(R.string.device_geo_notifications_off), Modifier)
            TextButton(onClick = { runCatching { context.startActivity(context.appDeviceSettings()) } }) {
                Text(stringResource(R.string.device_permission_settings))
            }
        }
        else -> TextButton(enabled = enabled, onClick = refresh) { Text(stringResource(R.string.device_geo_refresh)) }
    }
}
