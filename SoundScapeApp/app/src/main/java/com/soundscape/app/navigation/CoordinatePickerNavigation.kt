package com.soundscape.app.navigation

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.location.LocationManager
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.repository.LocationProvider
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.device.hasForegroundLocation
import com.soundscape.app.presentation.map.CoordinatePickerLocation
import com.soundscape.app.presentation.map.CoordinatePickerScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow

private const val PICKER_PATH = "map/coordinate-picker"
private const val LATITUDE = "latitude"
private const val LONGITUDE = "longitude"
internal const val COORDINATE_PICKER_ROUTE = "$PICKER_PATH?$LATITUDE={$LATITUDE}&$LONGITUDE={$LONGITUDE}"
private val locationPermissions = arrayOf(
    Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
)

internal fun NavHostController.openCoordinatePicker(initial: GeoPoint? = null) {
    val route = initial?.let { "$PICKER_PATH?$LATITUDE=${it.latitude}&$LONGITUDE=${it.longitude}" } ?: PICKER_PATH
    navigate(route) { launchSingleTop = true }
}

internal fun NavGraphBuilder.installCoordinatePicker(
    controller: NavHostController, apiKey: String, offline: Flow<Boolean>?,
) {
    composable(
        COORDINATE_PICKER_ROUTE,
        arguments = listOf(LATITUDE, LONGITUDE).map { argument ->
            navArgument(argument) { type = NavType.StringType; nullable = true; defaultValue = null }
        },
    ) { entry ->
        val latitude = entry.arguments?.getString(LATITUDE)?.toDoubleOrNull()
        val longitude = entry.arguments?.getString(LONGITUDE)?.toDoubleOrNull()
        val initial = if (latitude != null && longitude != null) validatedPickerPoint(latitude, longitude) else null
        val isOffline = offline?.collectAsStateWithLifecycle(initialValue = false)?.value ?: false
        CoordinatePickerDestination(apiKey, initial, controller, entry, isOffline)
    }
}

@Composable
private fun CoordinatePickerDestination(
    apiKey: String, initial: GeoPoint?, controller: NavHostController, entry: NavBackStackEntry, offline: Boolean,
) {
    val model = hiltViewModel<CoordinatePickerAccess>()
    val account by model.session.accountId.collectAsStateWithLifecycle()
    val identity by model.session.signInIdentity.collectAsStateWithLifecycle()
    if (account == null || identity == null) {
        LaunchedEffect(entry) { if (controller.currentBackStackEntry == entry) controller.popBackStack() }
        return
    }
    val pickerOwner = rememberSaveable { account.toString() }
    val pickerIdentity = rememberSaveable { identity.toString() }
    if (pickerOwner != account.toString() || pickerIdentity != identity.toString()) {
        LaunchedEffect(entry) { if (controller.currentBackStackEntry == entry) controller.popBackStack() }
        return
    }

    CoordinatePickerScreen(
        apiKey, initial, locate = coordinatePickerLocation(model.location),
        onCancel = { if (controller.currentBackStackEntry == entry) controller.popBackStack() },
        onConfirm = { point ->
            if (controller.currentBackStackEntry == entry && model.session.accountId.value == account &&
                model.session.signInIdentity.value == identity
            ) {
                controller.previousBackStackEntry?.savedStateHandle?.publishPickerResult(point)
                controller.popBackStack()
            }
        },
        offline = offline,
    )
}

@Composable
private fun coordinatePickerLocation(provider: LocationProvider): suspend () -> CoordinatePickerLocation {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val permission = remember { PickerLocationPermission() }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permission.request?.complete(context.hasForegroundLocation())
    }
    return {
        val granted = context.hasForegroundLocation() || permission.await { launcher.launch(locationPermissions) }
        when {
            granted -> context.coordinatePickerFix(provider)
            activity != null && !activity.canExplainLocationPermission() ->
                CoordinatePickerLocation.SettingsRequired {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        "package:${context.packageName}".toUri()))
                }
            else -> CoordinatePickerLocation.Denied
        }
    }
}

private suspend fun Context.coordinatePickerFix(provider: LocationProvider): CoordinatePickerLocation =
    when (val result = provider.currentLocation()) {
        is DomainResult.Success -> CoordinatePickerLocation.Fixed(result.value)
        is DomainResult.Failure -> when {
            result.error == DomainError.LocationPermissionDenied -> CoordinatePickerLocation.Denied
            getSystemService(LocationManager::class.java)?.let(LocationManagerCompat::isLocationEnabled) == false ->
                CoordinatePickerLocation.SettingsRequired {
                    startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                }
            else -> CoordinatePickerLocation.Unavailable
        }
    }

private fun Activity.canExplainLocationPermission() = ActivityCompat.shouldShowRequestPermissionRationale(
    this, Manifest.permission.ACCESS_COARSE_LOCATION,
)

private class PickerLocationPermission {
    var request: CompletableDeferred<Boolean>? = null
        private set

    suspend fun await(launch: () -> Unit): Boolean {
        val pending = request ?: CompletableDeferred<Boolean>().also {
            request = it
            launch()
        }
        try {
            return pending.await()
        } finally {
            if (pending.isCompleted) request = null
        }
    }
}

@HiltViewModel
internal class CoordinatePickerAccess @Inject constructor(
    val session: ProfileSession,
    val location: LocationProvider,
) : ViewModel()
