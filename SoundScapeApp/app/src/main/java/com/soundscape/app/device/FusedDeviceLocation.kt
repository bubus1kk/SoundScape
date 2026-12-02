package com.soundscape.app.device

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.core.location.LocationManagerCompat
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.gms.tasks.Task
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.repository.LocationProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal fun Context.hasPermission(permission: String): Boolean =
    checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

internal fun Context.hasForegroundLocation(): Boolean =
    hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION) || hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)

internal fun Context.hasLocationServices(): Boolean =
    GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(this) == ConnectionResult.SUCCESS &&
        getSystemService(LocationManager::class.java)?.let(LocationManagerCompat::isLocationEnabled) == true

/** Obtains a single foreground fix, bounded by age and acquisition time. */
internal class FusedDeviceLocation @Inject constructor(
    @ApplicationContext private val context: Context,
) : LocationProvider {
    @SuppressLint("MissingPermission")
    override suspend fun currentLocation(): DomainResult<GeoPoint> = withContext(Dispatchers.IO) {
        when {
            !context.hasForegroundLocation() -> DomainResult.Failure(DomainError.LocationPermissionDenied)
            !context.hasLocationServices() -> DomainResult.Failure(DomainError.LocationUnavailable)
            else -> acquireLocation()
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun acquireLocation(): DomainResult<GeoPoint> {
        val token = CancellationTokenSource()
        val priority = if (context.hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)) {
            Priority.PRIORITY_HIGH_ACCURACY
        } else Priority.PRIORITY_BALANCED_POWER_ACCURACY
        val request = CurrentLocationRequest.Builder()
            .setPriority(priority)
            .setMaxUpdateAgeMillis(MAX_FIX_AGE_MS)
            .setDurationMillis(LOCATION_TIMEOUT_MS)
            .build()
        return try {
            withTimeoutOrNull(LOCATION_TIMEOUT_MS) {
                val location = LocationServices.getFusedLocationProviderClient(context)
                    .getCurrentLocation(request, token.token).awaitResult(token::cancel)
                when {
                    !context.hasForegroundLocation() -> DomainResult.Failure(DomainError.LocationPermissionDenied)
                    location == null -> DomainResult.Failure(DomainError.LocationUnavailable)
                    else -> GeoPoint.create(location.latitude, location.longitude)
                }
            } ?: DomainResult.Failure(DomainError.Timeout)
        } catch (_: SecurityException) {
            DomainResult.Failure(DomainError.LocationPermissionDenied)
        } catch (_: ApiException) {
            DomainResult.Failure(DomainError.LocationUnavailable)
        }
    }

    private companion object {
        const val MAX_FIX_AGE_MS = 15_000L
        const val LOCATION_TIMEOUT_MS = 12_000L
    }
}

internal suspend fun <T> Task<T>.awaitResult(cancel: () -> Unit = {}): T =
    suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        addOnCompleteListener(Executor { it.run() }) { task ->
            when {
                task.isCanceled -> continuation.cancel()
                task.isSuccessful -> continuation.resume(task.result)
                else -> continuation.resumeWithException(task.exception ?: IllegalStateException("Task failed"))
            }
        }
    }
