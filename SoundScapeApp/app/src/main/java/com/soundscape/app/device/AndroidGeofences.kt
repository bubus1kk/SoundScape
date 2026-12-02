package com.soundscape.app.device

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.GeofenceStatusCodes
import com.google.android.gms.location.LocationServices
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeofenceRadius
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.MapPlaceKind
import com.soundscape.app.core.domain.model.MusicGeofence
import com.soundscape.app.core.domain.model.MusicPlace
import com.soundscape.app.core.domain.repository.DiscoverySettings
import com.soundscape.app.core.domain.repository.GeofenceEntries
import com.soundscape.app.core.domain.repository.GeofenceMonitor
import com.soundscape.app.core.domain.repository.ProfileSession
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal const val PLACE_CHANNEL = "music_geofences"
internal const val MAX_ACTIVE_ZONES = 20
internal const val PLACE_EVENT_ACTION = "com.soundscape.app.GEOFENCE_OPEN"
internal const val PLACE_EVENT_KIND = "com.soundscape.app.GEOFENCE_KIND"
internal const val PLACE_EVENT_ID = "com.soundscape.app.GEOFENCE_PLACE"

internal fun Context.canMonitorPlaces() = hasLocationServices() &&
    DevicePermission.Precise.granted(this) && DevicePermission.Background.granted(this) && canNotifyPlaces()

/** Maintains the platform registrations and the persistent list of accepted request IDs. */
@Singleton
internal class AndroidGeofences @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: DiscoverySettings,
    private val session: ProfileSession,
) : GeofenceMonitor, GeofenceEntries {
    private val lock = Mutex()
    private val prefs by lazy { context.getSharedPreferences("device_geofences", Context.MODE_PRIVATE) }
    private val client by lazy { LocationServices.getGeofencingClient(context) }
    private val entries = MutableSharedFlow<UUID>(extraBufferCapacity = 1)
    private val count = MutableStateFlow(0)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var expiry: Job? = null

    @Volatile internal var lastAddStatusCode: Int? = null
        private set
    override val enteredPlaceIds = entries.asSharedFlow()
    val registrationCount = count.asStateFlow()

    override suspend fun replace(regions: List<MusicGeofence>): DomainResult<Unit> = transact {
        session.restore()
        val account = session.accountId.value?.toString().orEmpty()
        val saved = readZones()
        val desired = regions.distinctBy { it.place.id }.take(MAX_ACTIVE_ZONES)
            .map { Zone(it.place.id, it.place.coordinates, it.radius, it.place.kind) }.sortedBy { it.placeId }
        val allowed = desired.isNotEmpty() && settings.preferences.first().geofencingEnabled &&
            context.canMonitorPlaces()
        val valid = desired.takeIf { allowed }.orEmpty()
        val now = System.currentTimeMillis()
        val sameZones = prefs.getString(KEY_ACCOUNT, null) == account && saved == valid && valid.isNotEmpty()
        val registered = currentRevision(now) != null &&
            context.geofencePendingIntent(PendingIntent.FLAG_NO_CREATE) != null
        if (sameZones && registered) {
            publishCount(valid.size, prefs.getLong(KEY_VERIFIED_AT, 0))
        } else {
            clear()
            if (valid.isNotEmpty()) install(valid, account, now)
        }
        if (regions.isNotEmpty() && !allowed) DomainResult.Failure(DomainError.LocationUnavailable)
        else DomainResult.Success(Unit)
    }

    /** Reads only fresh public targets owned by the current app session. */
    suspend fun rememberedPlaces(): List<MusicPlace> = withContext(Dispatchers.IO) {
        session.restore()
        if (prefs.getString(KEY_ACCOUNT, null) != session.accountId.value?.toString().orEmpty() ||
            currentRevision(System.currentTimeMillis()) == null) emptyList()
        else readZones().map { MusicPlace(it.placeId, "", it.point, kind = it.kind) }
    }

    /** Marks a platform error without discarding still-current public targets. */
    suspend fun invalidateRegistration() = transact {
        context.geofencePendingIntent(PendingIntent.FLAG_NO_CREATE)?.cancel()
        count.value = 0
        DomainResult.Success(Unit)
    }

    /** Reinstalls the saved, unexpired zones after Android removes the registration at boot. */
    suspend fun restoreAfterBoot() = transact {
        session.restore()
        val now = System.currentTimeMillis()
        val account = session.accountId.value?.toString().orEmpty()
        val verifiedAt = prefs.getLong(KEY_VERIFIED_AT, 0)
        val valid = currentRevision(now) != null && prefs.getString(KEY_ACCOUNT, null) == account &&
            context.canMonitorPlaces() && settings.preferences.first().geofencingEnabled
        val zones = if (valid) readZones() else emptyList()
        clear()
        if (zones.isNotEmpty()) install(zones, account, verifiedAt)
        DomainResult.Success(Unit)
    }

    /** Accepts a fresh ENTER event from a current registration, with one persisted global cooldown. */
    suspend fun takeEntry(requests: List<String>, notify: (UUID, MapPlaceKind) -> Unit) = transact {
        session.restore()
        val now = System.currentTimeMillis()
        val preferences = settings.preferences.first()
        val revision = currentRevision(now)
        val sameAccount = prefs.getString(KEY_ACCOUNT, null) == session.accountId.value?.toString().orEmpty()
        val allowed = sameAccount && preferences.geofencingEnabled && context.canMonitorPlaces()
        val ready = cooldownElapsed(prefs.getLong(KEY_LAST_NOTIFICATION, 0), now) &&
            context.geofencePendingIntent(PendingIntent.FLAG_NO_CREATE) != null
        if (revision != null && allowed && ready) {
            val zone = readZones().firstOrNull {
                it.radius == preferences.geofenceRadius && requestId(it.placeId, revision) in requests
            }
            if (zone != null && prefs.edit().putLong(KEY_LAST_NOTIFICATION, now).commit()) {
                notify(zone.placeId, zone.kind)
                entries.tryEmit(zone.placeId)
            }
        }
        DomainResult.Success(Unit)
    }

    /** Drops locally visible authorization immediately, even when Android has already revoked permission. */
    private suspend fun clear() {
        check(prefs.edit().remove(KEY_ZONES).remove(KEY_ACCOUNT).remove(KEY_REVISION).remove(KEY_VERIFIED_AT).commit())
        expiry?.cancel()
        count.value = 0
        context.getSystemService(NotificationManager::class.java)?.cancel(PLACE_NOTIFICATION_TAG, PLACE_NOTIFICATION_ID)
        val callback = context.geofencePendingIntent(PendingIntent.FLAG_NO_CREATE) ?: return
        try {
            withTimeoutOrNull(PLATFORM_TIMEOUT_MS) { client.removeGeofences(callback).awaitResult() }
        } catch (_: SecurityException) {
            // A revoked permission can prevent removal. Cancelling the callback drops the platform registrations.
        } catch (_: ApiException) {
            // Play Services can remove registrations when the matching PendingIntent is cancelled.
        } finally {
            callback.cancel()
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun install(zones: List<Zone>, account: String, verifiedAt: Long) {
        val revision = UUID.randomUUID().toString()
        val request = GeofencingRequest.Builder().setInitialTrigger(0)
            .addGeofences(zones.map { it.platformGeofence(revision, verifiedAt) }).build()
        val callback = checkNotNull(context.geofencePendingIntent(0))
        var complete = false
        lastAddStatusCode = null
        try {
            val applied = withTimeoutOrNull(PLATFORM_TIMEOUT_MS) {
                client.addGeofences(request, callback).awaitResult()
                true
            }
            if (applied != true) throw GeofenceAddTimeout()
            val sameAccount = account == session.accountId.value?.toString().orEmpty()
            check(context.canMonitorPlaces() && sameAccount)
            check(prefs.edit().putStringSet(KEY_ZONES, zones.map { it.encoded() }.toSet())
                .putString(KEY_ACCOUNT, account).putString(KEY_REVISION, revision).putLong(KEY_VERIFIED_AT, verifiedAt)
                .commit())
            publishCount(zones.size, verifiedAt)
            complete = true
        } catch (failure: ApiException) {
            lastAddStatusCode = failure.statusCode
            throw failure
        } finally {
            if (!complete) callback.cancel()
        }
    }

    private fun publishCount(active: Int, verifiedAt: Long) {
        expiry?.cancel()
        count.value = active
        expiry = scope.launch {
            val remaining = verifiedAt + ZONE_DURATION_MS - System.currentTimeMillis()
            delay(remaining.coerceAtLeast(0))
            lock.withLock {
                if (currentRevision(System.currentTimeMillis()) == null) count.value = 0
            }
        }
    }

    private fun readZones() = prefs.getStringSet(KEY_ZONES, emptySet()).orEmpty().mapNotNull(Zone::parse)
        .sortedBy { it.placeId }

    private fun currentRevision(now: Long) = prefs.getString(KEY_REVISION, null)
        ?.takeIf { now - prefs.getLong(KEY_VERIFIED_AT, 0) in 0 until ZONE_DURATION_MS }

    private suspend fun transact(operation: suspend () -> DomainResult<Unit>) = withContext(Dispatchers.IO) {
        lock.withLock {
            withContext(NonCancellable) {
                try {
                    operation()
                } catch (_: SecurityException) {
                    DomainResult.Failure(DomainError.LocationPermissionDenied)
                } catch (failure: ApiException) {
                    val error = when (failure.statusCode) {
                        GeofenceStatusCodes.GEOFENCE_INSUFFICIENT_LOCATION_PERMISSION ->
                            DomainError.LocationPermissionDenied
                        else -> DomainError.LocationUnavailable
                    }
                    DomainResult.Failure(error)
                } catch (_: GeofenceAddTimeout) {
                    DomainResult.Failure(DomainError.Timeout)
                } catch (_: IllegalStateException) {
                    DomainResult.Failure(DomainError.Unexpected)
                }
            }
        }
    }

    private data class Zone(
        val placeId: UUID, val point: GeoPoint, val radius: GeofenceRadius, val kind: MapPlaceKind,
    ) {
        fun encoded() = "$placeId|${point.latitude}|${point.longitude}|${radius.name}|${kind.name}"

        fun platformGeofence(revision: String, verifiedAt: Long): Geofence = Geofence.Builder()
            .setRequestId(requestId(placeId, revision))
            .setCircularRegion(point.latitude, point.longitude, radius.meters.toFloat())
            .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER)
            .setExpirationDuration((verifiedAt + ZONE_DURATION_MS - System.currentTimeMillis()).coerceAtLeast(1))
            .build()

        companion object {
            fun parse(value: String): Zone? = runCatching {
                val parts = value.split('|')
                val (place, latitude, longitude) = parts
                val point = GeoPoint.create(latitude.toDouble(), longitude.toDouble()) as DomainResult.Success
                val kind = parts.getOrNull(ZONE_KIND_INDEX)?.let(MapPlaceKind::valueOf) ?: MapPlaceKind.CITY
                Zone(UUID.fromString(place), point.value, GeofenceRadius.valueOf(parts[ZONE_RADIUS_INDEX]), kind)
            }.getOrNull()
        }
    }

    private companion object {
        const val ZONE_RADIUS_INDEX = 3
        const val ZONE_KIND_INDEX = 4
        const val PLATFORM_TIMEOUT_MS = 4_000L
        const val ZONE_DURATION_MS = 24 * 60 * 60 * 1_000L
        const val KEY_ZONES = "zones"
        const val KEY_ACCOUNT = "account"
        const val KEY_REVISION = "revision"
        const val KEY_VERIFIED_AT = "verified_at"
        const val KEY_LAST_NOTIFICATION = "last_notification"
    }
}

private class GeofenceAddTimeout : RuntimeException()

private fun Context.geofencePendingIntent(flags: Int): PendingIntent? {
    val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
    return PendingIntent.getBroadcast(this, 0, Intent(this, GeofenceReceiver::class.java), flags or mutable)
}

internal const val PLACE_NOTIFICATION_TAG = "music-place"
internal const val PLACE_NOTIFICATION_ID = 1
internal const val NOTIFICATION_COOLDOWN_MS = 30 * 60 * 1_000L

internal fun requestId(id: UUID, revision: String) = "$id:$revision"

internal fun cooldownElapsed(last: Long, now: Long) = last == 0L || now - last >= NOTIFICATION_COOLDOWN_MS
