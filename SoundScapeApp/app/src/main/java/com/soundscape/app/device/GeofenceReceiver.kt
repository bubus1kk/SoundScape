package com.soundscape.app.device

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent
import com.soundscape.app.MainActivity
import com.soundscape.app.R
import com.soundscape.app.core.domain.model.MapPlaceKind
import dagger.hilt.android.AndroidEntryPoint
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Receives only explicit Play Services callbacks and Android reinitialization broadcasts. */
@AndroidEntryPoint
class GeofenceReceiver : BroadcastReceiver() {
    @Inject internal lateinit var zones: AndroidGeofences

    /** Dispatches validated device events to the persistent registration adapter. */
    override fun onReceive(context: Context, intent: Intent) {
        val restore = intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        val event = if (restore) null else GeofencingEvent.fromIntent(intent)
        if (!restore && event == null) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when {
                    restore -> zones.restoreAfterBoot()
                    event?.hasError() == true -> zones.invalidateRegistration()
                    event?.geofenceTransition == Geofence.GEOFENCE_TRANSITION_ENTER -> {
                        val requests = event.triggeringGeofences.orEmpty().map(Geofence::getRequestId)
                        if (requests.isNotEmpty()) zones.takeEntry(requests) { id, kind ->
                            showPlaceNotification(context, id, kind)
                        }
                    }
                    else -> Unit
                }
            } finally {
                pending.finish()
            }
        }
    }


}

internal fun Context.createPlaceNotificationChannel() {
    getSystemService(NotificationManager::class.java)?.createNotificationChannel(
        NotificationChannel(PLACE_CHANNEL, getString(R.string.device_notification_channel),
            NotificationManager.IMPORTANCE_DEFAULT).apply {
            lockscreenVisibility = Notification.VISIBILITY_SECRET
        },
    )
}

@SuppressLint("MissingPermission")
private fun showPlaceNotification(context: Context, id: UUID, kind: MapPlaceKind) {
    context.createPlaceNotificationChannel()
    if (!context.canNotifyPlaces()) return
    val intent = Intent(context, MainActivity::class.java).setAction(PLACE_EVENT_ACTION)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .putExtra(PLACE_EVENT_ID, id.toString())
        .putExtra(PLACE_EVENT_KIND, kind.name)
    val content = PendingIntent.getActivity(context, 0, intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    val notification = NotificationCompat.Builder(context, PLACE_CHANNEL)
        .setSmallIcon(android.R.drawable.ic_dialog_map)
        .setContentTitle(context.getString(R.string.device_notification_title))
        .setContentText(context.getString(R.string.device_notification_body))
        .setVisibility(NotificationCompat.VISIBILITY_SECRET)
        .setAutoCancel(true)
        .setContentIntent(content)
        .build()
    context.getSystemService(NotificationManager::class.java)
        ?.notify(PLACE_NOTIFICATION_TAG, PLACE_NOTIFICATION_ID, notification)
}
