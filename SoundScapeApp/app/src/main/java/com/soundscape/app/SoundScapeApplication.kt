package com.soundscape.app

import android.app.Application
import com.soundscape.app.core.domain.repository.ProfileSession
import com.soundscape.app.offline.OfflineWork
import dagger.hilt.android.HiltAndroidApp
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Application entry point for account-bound background work. */
@HiltAndroidApp
class SoundScapeApplication : Application() {
    @Inject lateinit var profile: ProfileSession
    @Inject internal lateinit var offlineWork: OfflineWork

    override fun onCreate() {
        super.onCreate()
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            var previous: UUID? = null
            profile.accountId.collect { current ->
                try {
                    previous?.let { offlineWork.cancel(it) }
                    current?.let { offlineWork.requestSync() }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    // Room keeps pending requests available for a later launch or manual sync.
                } finally {
                    previous = current
                }
            }
        }
    }
}
