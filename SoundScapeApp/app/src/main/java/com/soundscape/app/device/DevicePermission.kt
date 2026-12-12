package com.soundscape.app.device

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.app.NotificationManagerCompat
import com.soundscape.app.R
import com.soundscape.app.presentation.map.MapPermissionState

internal enum class DevicePermission(val permission: String, val explanation: Int) {
    Nearby(Manifest.permission.ACCESS_COARSE_LOCATION, R.string.device_permission_nearby),
    Precise(Manifest.permission.ACCESS_FINE_LOCATION, R.string.device_permission_precise),
    Background(Manifest.permission.ACCESS_BACKGROUND_LOCATION, R.string.device_permission_background),
    Notifications(Manifest.permission.POST_NOTIFICATIONS, R.string.device_permission_notifications);

    fun granted(context: Context): Boolean = when (this) {
        Nearby -> context.hasForegroundLocation()
        Precise -> context.hasPermission(permission)
        Background -> Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || context.hasPermission(permission)
        Notifications -> Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || context.hasPermission(permission)
    }

    fun request(): Array<String> = when (this) {
        Precise -> arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, permission)
        else -> arrayOf(permission)
    }
}

internal fun Context.canNotifyPlaces() =
    DevicePermission.Notifications.granted(this) && NotificationManagerCompat.from(this).areNotificationsEnabled() &&
        NotificationManagerCompat.from(this).getNotificationChannel(PLACE_CHANNEL)?.importance !=
        android.app.NotificationManager.IMPORTANCE_NONE

/** Keeps system permission requests tied to an explicit action and its explanation. */
@Composable
internal fun DevicePermissionGate(
    onGranted: (DevicePermission) -> Unit,
    onDenied: (DevicePermission) -> Unit = {},
    locationPanel: (@Composable (MapPermissionState, () -> Unit, () -> Unit) -> Unit)? = null,
    devicePanel: (@Composable (DevicePermission, Boolean, () -> Unit, () -> Unit) -> Unit)? = null,
    content: @Composable ((DevicePermission) -> Unit, Boolean) -> Unit,
) {
    val context = LocalContext.current
    val activity = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
        .filterIsInstance<Activity>().first()
    val granted by rememberUpdatedState(onGranted)
    val denied by rememberUpdatedState(onDenied)
    val history = remember(context) { context.getSharedPreferences("device_permissions", Context.MODE_PRIVATE) }
    var explanation by rememberSaveable { mutableStateOf<DevicePermission?>(null) }
    var mapDenial by rememberSaveable { mutableStateOf<MapPermissionState?>(null) }
    var pending by rememberSaveable { mutableStateOf<DevicePermission?>(null) }

    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val permission = pending
        pending = null
        if (permission != null) {
            if (permission.granted(context)) {
                history.edit().remove(permission.name).apply()
                granted(permission)
            } else {
                if (result.isNotEmpty()) storeDenial(activity, history, permission)
                if (permission == DevicePermission.Nearby && locationPanel != null) {
                    mapDenial = mapPermissionDenial(activity, permission, history, result.isNotEmpty())
                } else {
                    denied(permission)
                }
            }
        }
    }

    content({ permission ->
        if (pending == null && explanation == null && mapDenial == null) {
            if (permission.granted(context)) {
                history.edit().remove(permission.name).apply()
                granted(permission)
            } else {
                explanation = permission
            }
        }
    }, explanation != null || pending != null || mapDenial != null)

    DevicePermissionPanel(activity, history, explanation, mapDenial, locationPanel, devicePanel, close = {
        explanation = null
        mapDenial = null
    }) { permission ->
        pending = permission
        request.launch(permission.request())
    }
}

@Composable
private fun DevicePermissionPanel(
    activity: Activity,
    history: SharedPreferences,
    permission: DevicePermission?,
    mapDenial: MapPermissionState?,
    locationPanel: (@Composable (MapPermissionState, () -> Unit, () -> Unit) -> Unit)?,
    devicePanel: (@Composable (DevicePermission, Boolean, () -> Unit, () -> Unit) -> Unit)?,
    close: () -> Unit,
    launchRequest: (DevicePermission) -> Unit,
) {
    val proceed: (DevicePermission, Boolean) -> Unit = { target, settings ->
        close()
        if (settings) runCatching { activity.startActivity(activity.appDeviceSettings()) }
        else launchRequest(target)
    }
    if (locationPanel != null && (mapDenial != null || permission == DevicePermission.Nearby)) {
        val state = mapDenial ?: if (needsSettings(activity, DevicePermission.Nearby, history)) {
            MapPermissionState.Settings
        } else {
            MapPermissionState.Explain
        }
        locationPanel(state, close) {
            when (state) {
                MapPermissionState.Settings -> proceed(DevicePermission.Nearby, true)
                MapPermissionState.Denied -> close()
                MapPermissionState.Explain -> proceed(DevicePermission.Nearby, false)
            }
        }
    } else if (permission != null && devicePanel != null) {
        val settings = permission.usesSettings(activity, history)
        devicePanel(permission, settings, close) { proceed(permission, settings) }
    } else if (permission != null) {
        PermissionExplanation(activity, permission, history.getInt(permission.name, 0), close) { settings ->
            proceed(permission, settings)
        }
    }
}

private fun mapPermissionDenial(
    activity: Activity, permission: DevicePermission, history: SharedPreferences, receivedResult: Boolean,
): MapPermissionState? = when {
    needsSettings(activity, permission, history) -> MapPermissionState.Settings
    receivedResult -> MapPermissionState.Denied
    else -> null
}

private fun needsSettings(activity: Activity, permission: DevicePermission, history: SharedPreferences) =
    history.getInt(permission.name, 0) > 0 && !activity.shouldShowRequestPermissionRationale(permission.permission)

@Composable
private fun PermissionExplanation(
    activity: Activity, permission: DevicePermission, attempts: Int, close: () -> Unit,
    proceed: (Boolean) -> Unit,
) {
    val backgroundSettings = permission.needsBackgroundSettings()
    val inSettings = backgroundSettings || (
        attempts >= 2 && !activity.shouldShowRequestPermissionRationale(permission.permission)
    )
    val message = if (backgroundSettings && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        stringResource(R.string.device_permission_background_option,
            activity.packageManager.backgroundPermissionOptionLabel)
    } else stringResource(permission.explanation)
    val instruction = if (inSettings && !backgroundSettings) {
        stringResource(R.string.device_permission_manually, message)
    } else message

    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.device_permission_title)) },
        text = { Text(instruction) },
        confirmButton = {
            TextButton(onClick = { proceed(inSettings) }) {
                Text(stringResource(if (inSettings) R.string.device_permission_settings else R.string.device_continue))
            }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.device_cancel)) } },
    )
}

private fun storeDenial(activity: Activity, history: SharedPreferences, permission: DevicePermission) {
    val previous = history.getInt(permission.name, 0)
    val rationale = activity.shouldShowRequestPermissionRationale(permission.permission)
    history.edit().putInt(permission.name, if (rationale) 1 else previous + 1).apply()
}

internal fun Context.appDeviceSettings() =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))

internal enum class DeviceSettingsDenial { Denied, Settings }

internal fun deviceSettingsDenial(context: Context, permission: DevicePermission): DeviceSettingsDenial? {
    val history = context.getSharedPreferences("device_permissions", Context.MODE_PRIVATE)
    val attempts = history.getInt(permission.name, 0)
    if (attempts == 0 || permission.granted(context)) return null
    val activity = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
        .filterIsInstance<Activity>().first()
    return if (attempts >= 2 && needsSettings(activity, permission, history)) DeviceSettingsDenial.Settings
    else DeviceSettingsDenial.Denied
}

private fun DevicePermission.usesSettings(activity: Activity, history: SharedPreferences) =
    needsBackgroundSettings() || (history.getInt(name, 0) >= 2 && needsSettings(activity, this, history))

private fun DevicePermission.needsBackgroundSettings() =
    this == DevicePermission.Background && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
