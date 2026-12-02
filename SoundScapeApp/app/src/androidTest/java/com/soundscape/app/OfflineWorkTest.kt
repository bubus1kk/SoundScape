package com.soundscape.app

import android.annotation.SuppressLint

import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.testing.TestListenableWorkerBuilder
import com.soundscape.app.offline.OfflineSyncWorker
import com.soundscape.app.offline.offlineRequest
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** WorkManager entry-point checks using its production request builder. */
@SuppressLint("RestrictedApi")
class OfflineWorkTest {
    @Test fun workIsNetworkConstrainedAndScopedByAccount() {
        val account = UUID.randomUUID()
        val other = UUID.randomUUID()
        val immediate = offlineRequest(account)
        val retry = offlineRequest(account, 15_000)
        assertTrue("offline-sync/$account" in immediate.tags)
        assertTrue("offline-sync/$other" !in immediate.tags)
        assertEquals(NetworkType.CONNECTED, retry.workSpec.constraints.requiredNetworkType)
        assertEquals(15_000L, retry.workSpec.initialDelay)
        assertEquals(setOf("account", "wake"), retry.workSpec.input.keyValueMap.keys)
    }

    @Test fun missingAccountCannotEnterDelivery() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val worker = TestListenableWorkerBuilder<OfflineSyncWorker>(context).build()
        assertEquals(ListenableWorker.Result.failure(), worker.doWork())
    }
}
