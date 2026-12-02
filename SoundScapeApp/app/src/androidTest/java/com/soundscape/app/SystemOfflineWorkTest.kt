package com.soundscape.app

import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.SyncOperationState
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.debug.OfflineAcceptanceResources
import com.soundscape.app.offline.OfflineWorkerEntryPoint
import dagger.hilt.android.EntryPointAccessors
import java.io.File
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Queues durable work in the production graph while the host controls real device connectivity. */
class SystemOfflineWorkTest {
    @Test
    fun queueWhileDisconnected() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("offlineSystem") == "true")
        requireLocalGateway()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.applicationContext as SoundScapeApplication
        val input = JSONObject(File(context.filesDir, "offline-system-fixture.json").readText())
        val resources = EntryPointAccessors.fromApplication(app, OfflineAcceptanceResources::class.java)
        val worker = EntryPointAccessors.fromApplication(app, OfflineWorkerEntryPoint::class.java)
        val connection = resources.connectivity()
        val account = app.profile.signIn(input.getString("email"), input.getString("password")).value().id
        val objectId = UUID.fromString(input.getString("objectId"))
        val track = UUID.fromString(input.getString("track"))
        ActivityScenario.launch(MainActivity::class.java).use {
            File(context.filesDir, "offline-system-signed-in").writeText(account.toString())
            withTimeout(60_000) {
                while (!connection.isOffline()) delay(250)
            }
            val draft = resources.drafts().save(LocalAccountScope.Account(account), objectId,
                LocalContentInput.Playlist(PlaylistInput("Offline system $objectId", Visibility.PRIVATE,
                    listOf(track))), null, null).value()
            val operation = worker.offlineSyncEngine().submit(draft).value()
            worker.offlineWork().enqueue(account)
            delay(3_000)
            val queued = resources.outbox().observe(account).first().single { row -> row.identity.objectId == objectId }
            assertEquals(SyncOperationState.Pending, queued.state)
            val work = WorkManager.getInstance(context).getWorkInfosForUniqueWork("offline-sync/$account").get()
            assertTrue(work.any { info -> info.state == WorkInfo.State.ENQUEUED && info.runAttemptCount == 0 })
            File(context.filesDir, "offline-system-queued").writeText(operation.identity.idempotencyKey.toString())
        }
    }

    @Test
    fun switchingAccountsCancelsTheActiveWorkerAndReplaysOriginalMutation() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("offlineWorkerRace") == "true")
        requireLocalGateway()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.applicationContext as SoundScapeApplication
        val input = JSONObject(File(context.filesDir, "offline-system-fixture.json").readText())
        val resources = EntryPointAccessors.fromApplication(app, OfflineAcceptanceResources::class.java)
        val worker = EntryPointAccessors.fromApplication(app, OfflineWorkerEntryPoint::class.java)
        val work = WorkManager.getInstance(context)
        val account = app.profile.signIn(input.getString("email"), input.getString("password")).value().id
        val scope = LocalAccountScope.Account(account)
        val objectId = UUID.fromString(input.getString("objectId"))
        val track = UUID.fromString(input.getString("track"))
        val draft = resources.drafts().save(scope, objectId,
            LocalContentInput.Playlist(PlaylistInput("Offline worker race $objectId", Visibility.PRIVATE,
                listOf(track))), null, null).value()
        val operation = worker.offlineSyncEngine().submit(draft).value()
        try {
            worker.offlineWork().enqueue(account)
            waitFor { File(context.filesDir, "offline-system-reply-held").isFile }
            assertEquals(SyncOperationState.Running, resources.outbox().observe(account).first().single().state)
            val active = work.getWorkInfosForUniqueWork("offline-sync/$account").get()
                .single { it.state == WorkInfo.State.RUNNING }
            app.profile.signOut()
            val other = app.profile.signIn(input.getString("otherEmail"), input.getString("otherPassword")).value().id
            waitFor { work.getWorkInfoById(active.id).get()?.state == WorkInfo.State.CANCELLED }
            waitFor { resources.outbox().observe(account).first().single().state == SyncOperationState.Pending }
            assertTrue(resources.outbox().observe(other).first().isEmpty())
            assertTrue(resources.drafts().observe(LocalAccountScope.Account(other)).first().isEmpty())
            File(context.filesDir, "offline-system-switched").writeText(operation.identity.idempotencyKey.toString())
            waitFor { File(context.filesDir, "offline-system-reply-released").isFile }
            assertEquals(other, app.profile.accountId.value)
            app.profile.signOut()
            assertEquals(account, app.profile.signIn(input.getString("email"), input.getString("password")).value().id)
            waitFor { resources.outbox().observe(account).first().isEmpty() }
            assertEquals(1L, resources.drafts().observe(scope).first().single().basedOnServerRevision)
        } finally {
            app.profile.signOut()
        }
    }

    private suspend fun waitFor(predicate: suspend () -> Boolean) = withTimeout(20_000) {
        while (!predicate()) delay(100)
    }

    private fun requireLocalGateway() {
        check(BuildConfig.SUPABASE_URL == "https://10.0.2.2:56431/") {
            "The system test requires the isolated AVD gateway"
        }
    }

    private fun <T> DomainResult<T>.value(): T = when (this) {
        is DomainResult.Success -> value
        is DomainResult.Failure -> throw AssertionError("Local fixture request failed: $error")
    }
}

