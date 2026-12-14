package com.soundscape.app.core.data.offline

import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.data.NetworkErrorMapper
import com.soundscape.app.core.data.RemoteCall
import com.soundscape.app.core.data.RemoteAccountRepository
import com.soundscape.app.core.data.RemoteMediaWriter
import com.soundscape.app.core.data.RemoteMusicDiary
import com.soundscape.app.core.data.RemoteMusicJourneys
import com.soundscape.app.core.data.RemoteMusicPins
import com.soundscape.app.core.data.RemotePlaylistReader
import com.soundscape.app.core.data.RemoteSocial
import com.soundscape.app.core.data.SessionAuthorization
import com.soundscape.app.core.data.SessionState
import com.soundscape.app.core.data.SessionStorage
import com.soundscape.app.core.data.StoredSession
import com.soundscape.app.core.data.SupabaseProfileSession
import com.soundscape.app.core.data.diary.DiaryDraftPhotoStore
import com.soundscape.app.core.data.diary.RoomDiaryDraftRepository
import com.soundscape.app.core.database.SoundScapeDatabase
import com.soundscape.app.core.database.ListeningPreferenceEntity
import com.soundscape.app.core.database.OfflineMetadataEntity
import com.soundscape.app.core.domain.model.AccountDeletionStatus
import com.soundscape.app.core.domain.model.DiaryDraftInput
import com.soundscape.app.core.domain.model.DiaryDraftPhoto
import com.soundscape.app.core.domain.model.DiaryDraftScope
import com.soundscape.app.core.domain.model.DiaryEntry
import com.soundscape.app.core.domain.model.DiaryInput
import com.soundscape.app.core.domain.model.DiaryQuery
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.MediaReference
import com.soundscape.app.core.domain.model.JourneyInput
import com.soundscape.app.core.domain.model.JourneyStop
import com.soundscape.app.core.domain.model.JourneyStopKind
import com.soundscape.app.core.domain.model.ListeningEvent
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.LocalContentInput
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.MusicPinInput
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.OfflineEdit
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.ShareKind
import com.soundscape.app.core.domain.model.SocialKind
import com.soundscape.app.core.domain.model.SocialTarget
import com.soundscape.app.core.domain.model.SyncOperation
import com.soundscape.app.core.domain.model.SyncOperationState
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.network.ApiCredentialsInterceptor
import com.soundscape.app.core.network.ConnectivityChecker
import com.soundscape.app.core.network.DiaryApi
import com.soundscape.app.core.network.JourneyApi
import com.soundscape.app.core.network.MediaWriteApi
import com.soundscape.app.core.network.NetworkConfig
import com.soundscape.app.core.network.PinApi
import com.soundscape.app.core.network.PlaylistsApi
import com.soundscape.app.core.network.ProfileApi
import com.soundscape.app.core.network.SessionApi
import com.soundscape.app.core.network.SocialApi
import dagger.Lazy
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InterruptedIOException
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

private const val LOCAL_HOST = "10.0.2.2"
private const val LOCAL_PORT = 56421

/** Opt-in test against the isolated AVD gateway and its independent Supabase accounts. */
class LocalOfflineDeliveryTest {
    @Test
    fun recentRecordingsAreDistinctReactiveAndScopedToTheCurrentPartition() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, SoundScapeDatabase::class.java).build()
        try {
            val repository = RoomListeningHistory(database.listeningHistoryDao())
            val account = LocalAccountScope.Account(UUID.randomUUID())
            val first = UUID.randomUUID()
            val second = UUID.randomUUID()
            val guest = UUID.randomUUID()
            suspend fun record(scope: LocalAccountScope, track: UUID, time: Long) {
                repository.record(scope, ListeningEvent(UUID.randomUUID(), track, Instant.ofEpochMilli(time)))
            }
            record(account, first, 1)
            record(account, second, 2)
            record(LocalAccountScope.Guest, guest, 4)
            val initial = CompletableDeferred<DomainResult<List<UUID>>>()
            val observed = async {
                withTimeout(5_000) {
                    repository.recentTracks(account, 2)
                        .onEach { initial.complete(it) }.drop(1).first()
                }
            }
            assertEquals(DomainResult.Success(listOf(second, first)), withTimeout(5_000) { initial.await() })
            record(account, first, 3)
            assertEquals(DomainResult.Success(listOf(first, second)), observed.await())
            assertEquals(DomainResult.Success(listOf(guest)), repository.recentTracks(LocalAccountScope.Guest, 2).first())
        } finally {
            database.close()
        }
    }

    private val arguments = InstrumentationRegistry.getArguments()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "real-offline-${UUID.randomUUID()}.db"
    private val clock = FixtureClock()
    private var database: SoundScapeDatabase? = null
    private lateinit var configuration: Map<String, String>

    @After fun cleanup() {
        database?.close()
        context.deleteDatabase(name)
    }

    @Test fun preparedReplaySurvivesRoomReopenAndAccountSwitchOnRealBackend() = runBlocking {
        val fixture = fixture()
        val a = fixture.signIn("a")
        val room = open()
        val draftId = UUID.randomUUID()
        val payload = LocalContentInput.Playlist(PlaylistInput("Offline replay $draftId", Visibility.PRIVATE,
            listOf(UUID.fromString(configuration.getValue("track")))))
        val draft = RoomContentDrafts(room, clock).save(LocalAccountScope.Account(a), draftId, payload, null, null).value()
        val outbox = RoomSyncOutbox(room, clock)
        val operation = fixture.engine(room, outbox).submit(draft).value()
        fixture.drop("save_playlist")
        assertNotNull(fixture.engine(room, outbox).drain(a).value())
        assertTrue(outbox.observe(a).first().single().state is SyncOperationState.Retryable)
        val prepared = room.syncOperationDao().get(a.toString(), operation.identity.idempotencyKey.toString())?.preparedPayload
        assertNotNull(prepared)
        assertEquals(1L, fixture.playlist.get(draftId).value().revision)

        fixture.session.signOut()
        val b = fixture.signIn("b")
        assertTrue(a != b)
        assertEquals(null, fixture.engine(room, outbox).drain(a).value())
        assertTrue(fixture.playlist.get(draftId) is DomainResult.Failure)
        assertTrue(outbox.observe(b).first().isEmpty())
        assertTrue(RoomContentDrafts(room, clock).observe(LocalAccountScope.Account(b)).first().isEmpty())

        fixture.session.signOut()
        assertEquals(a, fixture.signIn("a"))
        room.close()
        val restored = open()
        clock.advance()
        val resumed = RoomSyncOutbox(restored, clock)
        assertEquals(null, fixture.engine(restored, resumed).drain(a).value())
        assertEquals(1L, fixture.playlist.get(draftId).value().revision)
        val finished = restored.syncOperationDao().get(a.toString(), operation.identity.idempotencyKey.toString())
        assertEquals(COMPLETED, finished?.status)
        assertEquals(prepared, finished?.preparedPayload)
    }

    @Test fun pinCreateAndEditReplayWithOrderedPhotosOnRealBackend() = runBlocking {
        val fixture = fixture()
        val owner = fixture.signIn("a")
        val scope = LocalAccountScope.Account(owner)
        val room = open()
        val files = DiaryDraftPhotoStore(context, room.diaryDraftDao())
        val drafts = RoomContentDrafts(room, clock, files)
        val outbox = RoomSyncOutbox(room, clock)
        val engine = fixture.engine(room, outbox, files)
        val pinId = UUID.randomUUID()
        val track = UUID.fromString(configuration.getValue("track"))
        val ordered = List(2) { files.importSource("image/png") { png().inputStream() } }
        val attachments = ordered.map { MediaReference("$PIN_ATTACHMENT_PREFIX$it") }
        val start = LocalContentInput.Pin("SS12 local fixture", GeoPoint.create(48.860614123, 2.337644567).value(),
            listOf(track), Visibility.PRIVATE, attachments)
        val initialDraft = drafts.save(scope, pinId, start, null, null).value()
        val queued = engine.submit(initialDraft).value()
        assertEquals(pinId, queued.identity.objectId)
        assertEquals(null, queued.identity.expectedRevision)
        fixture.drop("save_music_pin")
        assertNotNull(engine.drain(owner).value())
        val created = fixture.pins.get(pinId).value()
        assertEquals(1L, created.revision)
        assertEquals(start.coordinates, created.coordinates)
        assertEquals(start.trackIds, created.trackIds)
        assertEquals(ordered.map { "users/$owner/$it.png" }, created.photos.map { it.value })
        clock.advance()
        assertEquals(null, engine.drain(owner).value())
        assertEquals(created, fixture.pins.get(pinId).value())
        fixture.session.signOut()
        assertTrue(fixture.pins.get(pinId) is DomainResult.Failure)
        assertTrue(owner != fixture.signIn("b"))
        assertTrue(fixture.pins.get(pinId) is DomainResult.Failure)
        fixture.session.signOut()
        assertEquals(owner, fixture.signIn("a"))

        val local = drafts.observe(scope).first().single()
        val edited = start.copy(title = "SS12 revised fixture", photos = created.photos.reversed(),
            coordinates = GeoPoint.create(48.861234567, 2.338765432).value(),
            visitDate = LocalDate.of(2026, 12, 14), description = "Synthetic atmosphere",
            visibility = Visibility.PUBLIC)
        val updated = drafts.save(scope, pinId, edited, local.revision, local.basedOnServerRevision).value()
        assertEquals(1L, engine.submit(updated).value().identity.expectedRevision)
        assertEquals(null, engine.drain(owner).value())
        val saved = fixture.pins.get(pinId).value()
        assertEquals(pinId, saved.id)
        assertEquals(2L, saved.revision)
        assertEquals(edited.coordinates, saved.coordinates)
        assertEquals(edited.photos, saved.photos)
        assertEquals(edited.visitDate, saved.visitDate)
        assertEquals(edited.description, saved.description)
        val applied = drafts.observe(scope).first().single()
        val stale = drafts.save(scope, pinId, edited.copy(title = "Stale edit"), applied.revision, 1).value()
        engine.submit(stale).value()
        assertEquals(null, engine.drain(owner).value())
        assertTrue(outbox.observe(owner).first().single().state is SyncOperationState.Conflict)
        assertEquals(saved, fixture.pins.get(pinId).value())
        fixture.session.signOut()
        assertEquals(Visibility.PUBLIC, fixture.pins.get(pinId).value().visibility)
    }

    @Test fun delayedCommittedResponseCannotCrossAccountSwitchOrLoseThePreparedBody() = runBlocking {
        val fixture = fixture()
        val a = fixture.signIn("a")
        val room = open()
        val drafts = RoomContentDrafts(room, clock)
        val outbox = RoomSyncOutbox(room, clock)
        val id = UUID.randomUUID()
        val input = LocalContentInput.Playlist(PlaylistInput("Race $id", Visibility.PRIVATE,
            listOf(UUID.fromString(configuration.getValue("track")))))
        val draft = drafts.save(LocalAccountScope.Account(a), id, input, null, null).value()
        val engine = fixture.engine(room, outbox)
        val operation = engine.submit(draft).value()
        val key = operation.identity.idempotencyKey.toString()
        val gate = fixture.delayPlaylistReply()
        val running = async { engine.drain(a) }
        val b = try {
            assertTrue(withContext(Dispatchers.IO) { gate.committed.await(15, TimeUnit.SECONDS) })
            assertTrue(outbox.observe(a).first().single().state is SyncOperationState.Running)
            fixture.session.signOut()
            val other = fixture.signIn("b")
            assertTrue(outbox.observe(other).first().isEmpty())
            assertTrue(drafts.observe(LocalAccountScope.Account(other)).first().isEmpty())
            assertTrue(fixture.playlist.get(id) is DomainResult.Failure)
            assertEquals(null, engine.drain(other).value())
            running.cancel()
            other
        } finally {
            gate.release.countDown()
        }
        running.join()
        assertEquals(b, fixture.session.accountId.value)
        val pending = checkNotNull(room.syncOperationDao().get(a.toString(), key))
        assertEquals(PENDING, pending.status)
        val frozen = checkNotNull(pending.preparedPayload)
        assertEquals(listOf(a), fixture.playlistRequests.map { it.first })
        fixture.session.signOut()
        assertEquals(a, fixture.signIn("a"))
        assertEquals(null, engine.drain(a).value())
        val completed = checkNotNull(room.syncOperationDao().get(a.toString(), key))
        assertEquals(COMPLETED, completed.status)
        assertEquals(frozen, completed.preparedPayload)
        assertEquals(listOf(a to frozen, a to frozen), fixture.playlistRequests.toList())
        assertEquals(1L, fixture.playlist.get(id).value().revision)
    }

    @Test fun diaryListUsesAuthorizedRowsAndRetainsOnlyTheCurrentAccountsOfflinePage() = runBlocking {
        val fixture = fixture()
        val account = fixture.signIn("a")
        val diary = fixture.diaryWithCache(fixture.metadata(open()))
        val id = UUID.randomUUID()
        val location = "SS16 fixture $id"
        val date = LocalDate.of(2026, 10, 14)
        val query = DiaryQuery(from = date, until = date, locationQuery = location)
        val track = UUID.fromString(configuration.getValue("track"))
        val point = GeoPoint.create(48.85, 2.35).value()
        val saved = diary.create(id, DiaryInput("SS16 fixture", date, listOf(track),
            locationName = location, coordinates = point)).value()
        try {
            fun assertOwn(rows: List<DiaryEntry>) {
                val row = rows.single()
                assertEquals(id, row.id)
                assertEquals(account, row.ownerId)
                assertEquals(point, row.coordinates)
                assertEquals(Visibility.PRIVATE, row.visibility)
                assertTrue(row.photos.isEmpty())
            }
            assertOwn(diary.list(query).value().items)
            assertTrue(diary.list(query.copy(mapOnly = true)).value().items.any { it.id == id })
            assertTrue(diary.list(query.copy(from = date.plusDays(1), until = null)).value().items.isEmpty())
            fixture.offline = true
            assertOwn(diary.list(query).value().items)
            fixture.offline = false
            fixture.session.signOut()
            fixture.signIn("b")
            assertTrue(diary.list(query).value().items.isEmpty())
            fixture.offline = true
            assertTrue(diary.list(query).value().items.isEmpty())
        } finally {
            fixture.offline = false
            fixture.session.signOut()
            fixture.signIn("a")
            diary.delete(MutationIdentity(account, id, UUID.randomUUID(), saved.revision)).value()
        }
    }

    @Test fun diaryEntryScopesOfflineDetailAndDeliversOnlyMatchingRevision() = runBlocking {
        val fixture = fixture()
        val account = fixture.signIn("a")
        val room = open()
        val diary = fixture.diaryWithCache(fixture.metadata(room))
        val id = UUID.randomUUID()
        val input = DiaryInput("SS17 fixture", LocalDate.of(2026, 9, 22),
            listOf(UUID.fromString(configuration.getValue("track"))), locationName = "Fixture City")
        val saved = diary.create(id, input).value()
        assertEquals(saved, diary.get(id).value())
        fixture.offline = true
        assertEquals(saved, diary.get(id).value())
        fixture.offline = false
        fixture.session.signOut()
        fixture.signIn("b")
        fixture.offline = true
        assertTrue(diary.get(id) is DomainResult.Failure)
        fixture.offline = false
        val denied = diary.get(id) as DomainResult.Failure
        assertTrue(denied.error == DomainError.NotFound || denied.error == DomainError.Forbidden)
        fixture.session.signOut()
        fixture.signIn("a")
        val outbox = RoomSyncOutbox(room, clock)
        val engine = fixture.engine(room, outbox, DiaryDraftPhotoStore(context, room.diaryDraftDao()))
        fun deletion(revision: Long) = SyncOperation(MutationIdentity(account, id, UUID.randomUUID(), revision),
            OfflineEdit.Delete(ShareKind.TRAVEL_EVENT))
        fixture.offline = true
        outbox.enqueue(deletion(saved.revision)).value()
        assertEquals(SyncOperationState.Pending, outbox.observe(account).first().single().state)
        fixture.offline = false
        val edited = diary.update(id, saved.revision, input.copy(title = "SS17 updated")).value()
        engine.drain(account).value()
        val conflict = outbox.observe(account).first().single()
        assertTrue(conflict.state is SyncOperationState.Conflict)
        assertEquals(edited, diary.get(id).value())
        engine.resolve(conflict, com.soundscape.app.core.domain.model.ConflictChoice.KeepRemote).value()
        outbox.enqueue(deletion(edited.revision)).value()
        engine.drain(account).value()
        assertTrue(outbox.observe(account).first().isEmpty())
        assertTrue(diary.get(id) is DomainResult.Failure)
        fixture.offline = true
        assertTrue(diary.get(id) is DomainResult.Failure)
    }

    @Test fun privateDiaryPhotoIsPreparedBeforeParentRequestAndReplayedWithoutDuplication() = runBlocking {
        val fixture = fixture()
        val a = fixture.signIn("a")
        val room = open()
        val draftId = UUID.randomUUID()
        val files = DiaryDraftPhotoStore(context, room.diaryDraftDao())
        val bytes = ByteArrayOutputStream().use { output ->
            val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
            try { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) } finally { bitmap.recycle() }
            output.toByteArray()
        }
        val photo = files.importSource("image/png") { bytes.inputStream() }
        val scope = DiaryDraftScope.Account(a)
        val repository = RoomDiaryDraftRepository(room.diaryDraftDao(), files, clock)
        val draft = repository.save(scope, draftId, DiaryDraftInput("Diary attachment",
            LocalDate.of(2026, 11, 29), "Fixture city",
            trackIds = listOf(UUID.fromString(configuration.getValue("track"))),
            photos = listOf(DiaryDraftPhoto(photo))), null).value()
        val outbox = RoomSyncOutbox(room, clock)
        val engine = fixture.engine(room, outbox, files)
        val operation = engine.submitDiary(draft).value()

        fixture.drop("save_travel_event")
        assertNotNull(engine.drain(a).value())
        val key = operation.identity.idempotencyKey.toString()
        val staged = checkNotNull(room.syncOperationDao().get(a.toString(), key))
        assertTrue(checkNotNull(staged.preparedPayload).contains("users/$a/$photo.png"))
        assertTrue(checkNotNull(staged.uploadedMedia).contains(photo.toString()))
        assertEquals(1, fixture.diary.get(draftId).value().photos.size)
        clock.advance()
        assertEquals(null, engine.drain(a).value())
        val synced = fixture.diary.get(draftId).value()
        assertEquals(1L, synced.revision)
        assertEquals(listOf("users/$a/$photo.png"), synced.photos.map { it.value })
        val replacement = files.importSource("image/png") { bytes.inputStream() }
        val prior = checkNotNull(repository.get(scope, draftId).value())
        val updated = repository.save(scope, draftId, prior.input.copy(
            photos = listOf(DiaryDraftPhoto(replacement)),
        ), prior.revision).value()
        engine.submitDiary(updated).value()

        fixture.blockUpload("$replacement.png")
        assertNotNull(engine.drain(a).value())
        assertTrue(outbox.observe(a).first().single().state is SyncOperationState.Retryable)
        assertEquals(1L, fixture.diary.get(draftId).value().revision)
        assertEquals(synced.photos, fixture.diary.get(draftId).value().photos)

        fixture.blockUpload(null)
        clock.advance()
        assertEquals(null, engine.drain(a).value())
        val finalized = fixture.diary.get(draftId).value()
        assertEquals(2L, finalized.revision)
        assertEquals(listOf("users/$a/$replacement.png"), finalized.photos.map { it.value })
        if (arguments.getString("offlineEdge") == "true") {
            assertCleanup(fixture, engine, a, photo, replacement)
        }
        val unqueued = checkNotNull(repository.get(scope, draftId).value())
        repository.delete(scope, draftId, unqueued.revision).value()
    }

    private suspend fun assertCleanup(
        fixture: Fixture, engine: OfflineSyncEngine, owner: UUID, detached: UUID, current: UUID,
    ) {
        assertTrue(fixture.imageAvailable(owner, detached))
        assertTrue(fixture.imageAvailable(owner, current))
        fixture.session.signOut()
        val other = fixture.signIn("b")
        assertTrue(!fixture.imageAvailable(owner, detached))
        assertTrue(!fixture.imageAvailable(owner, current))
        assertEquals(0, engine.cleanupAttachments(other).value())
        fixture.session.signOut()
        assertEquals(owner, fixture.signIn("a"))
        assertEquals(1, engine.cleanupAttachments(owner).value())
        assertTrue(!fixture.imageAvailable(owner, detached))
        assertTrue(fixture.imageAvailable(owner, current))
        assertEquals(0, engine.cleanupAttachments(owner).value())
        assertTrue(fixture.imageAvailable(owner, current))
    }

    @Test fun serverDenialEvictsPreviouslyPublicContentAndSavedPlaylistLink() = runBlocking {
        val fixture = fixture()
        val a = fixture.signIn("a")
        val room = open()
        val items = publicContent(UUID.fromString(configuration.getValue("track")))
        val metadata = fixture.metadata(room)
        val social = fixture.social(metadata)
        val page = PageRequest(limit = 50)
        val link = items.first()
        val writerRoom = Room.inMemoryDatabaseBuilder(context, SoundScapeDatabase::class.java).build()
        try {
            val writer = fixture.mutations(fixture.metadata(writerRoom))
            items.forEach { item -> writer.sendFixture(a, item.id, item.publicEdit, null) }
            fixture.session.signOut()
            fixture.signIn("b")
            items.forEach { assertTrue(fixture.read(it, metadata) is DomainResult.Success) }
            social.set(SocialTarget(SocialKind.SAVED_PLAYLIST, link.id), true).value()
            assertEquals(1, social.savedPlaylists(page).value().items.size)
            fixture.session.signOut()
            fixture.signIn("a")
            items.forEach { item -> writer.sendFixture(a, item.id, item.revokeEdit, 1) }
        } finally {
            writerRoom.close()
        }
        fixture.session.signOut()
        fixture.signIn("b")
        fixture.offline = true
        items.forEach { assertTrue(fixture.read(it, metadata) is DomainResult.Success) }
        assertEquals(1, social.savedPlaylists(page).value().items.size)
        fixture.offline = false
        items.forEach { item ->
            val result = fixture.read(item, metadata) as DomainResult.Failure
            assertTrue(result.error == DomainError.NotFound || result.error == DomainError.Forbidden)
        }
        fixture.offline = true
        items.forEach { assertEquals(DomainResult.Failure(DomainError.Network), fixture.read(it, metadata)) }
        assertEquals(DomainResult.Failure(DomainError.Network), social.savedPlaylists(page))
        fixture.offline = false
        assertTrue(social.savedPlaylists(page).value().items.isEmpty())
    }

    @Test fun confirmedDeletionPurgesOnlyTheDeletedAccountIncludingItsPrivateAttachment() = runBlocking {
        assumeTrue(arguments.getString("offlineEdge") == "true")
        val fixture = fixture()
        val a = fixture.signIn("delete")
        val room = open()
        val files = DiaryDraftPhotoStore(context, room.diaryDraftDao())
        val drafts = RoomDiaryDraftRepository(room.diaryDraftDao(), files, clock)
        val photo = files.importSource("image/png") { png().inputStream() }
        val track = UUID.fromString(configuration.getValue("track"))
        val diaryId = UUID.randomUUID()
        val input = DiaryDraftInput("Local retained diary", LocalDate.of(2026, 11, 29), "Fixture city",
            trackIds = listOf(track), photos = listOf(DiaryDraftPhoto(photo)))
        val aDraft = drafts.save(DiaryDraftScope.Account(a), diaryId, input, null).value()
        val outbox = RoomSyncOutbox(room, clock)
        fixture.engine(room, outbox, files).submitDiary(aDraft).value()
        seedAccountPartition(room, a, track)
        fixture.session.signOut()
        val b = fixture.signIn("b")
        seedAccountPartition(room, b, track)
        assertTrue(drafts.get(DiaryDraftScope.Account(b), diaryId).value() == null)
        fixture.session.signOut()
        assertEquals(a, fixture.signIn("delete"))
        assertTrue(outbox.observe(a).first().isNotEmpty())
        assertTrue(files.directory.listFiles().orEmpty().any { it.name.contains(photo.toString()) })

        val retired = mutableListOf<UUID>()
        val account = fixture.account(room, files) { retired += it }
        fixture.pendingDeletion = true
        assertEquals(AccountDeletionStatus.PENDING, account.deleteAccount().value())
        assertEquals(null, fixture.session.accountId.value)
        assertTrue(retired.isEmpty())
        assertTrue(outbox.observe(a).first().isNotEmpty())
        assertNotNull(drafts.get(DiaryDraftScope.Account(a), diaryId).value())
        fixture.pendingDeletion = false
        assertEquals(a, fixture.signIn("delete"))
        assertEquals(AccountDeletionStatus.DELETED, account.deleteAccount().value())
        assertEquals(listOf(a), retired)
        assertEquals(null, fixture.session.accountId.value)
        assertEquals(null, drafts.get(DiaryDraftScope.Account(a), diaryId).value())
        assertTrue(outbox.observe(a).first().isEmpty())
        assertTrue(files.directory.listFiles().orEmpty().none { it.name.contains(photo.toString()) })
        assertEquals(null, room.listeningHistoryDao().enabled(a.toString()).first())
        assertTrue(room.listeningHistoryDao().list(a.toString(), 10, 0).isEmpty())
        assertEquals(null, room.offlineMetadataDao().get(a.toString(), "PLAYLIST", "seed"))
        assertEquals(false, room.listeningHistoryDao().enabled(b.toString()).first())
        assertEquals(1, room.listeningHistoryDao().list(b.toString(), 10, 0).size)
        assertNotNull(room.offlineMetadataDao().get(b.toString(), "PLAYLIST", "seed"))
    }

    private suspend fun seedAccountPartition(room: SoundScapeDatabase, account: UUID, track: UUID) {
        val scope = account.toString()
        room.listeningHistoryDao().record(scope, UUID.randomUUID().toString(), track.toString(), clock.millis())
        room.listeningHistoryDao().setPreference(ListeningPreferenceEntity(scope, false))
        room.offlineMetadataDao().put(OfflineMetadataEntity(scope, "PLAYLIST", "seed", "{}", clock.millis()))
    }

    private fun png() = ByteArrayOutputStream().use { output ->
        val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        try { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) } finally { bitmap.recycle() }
        output.toByteArray()
    }

    private fun publicContent(track: UUID): List<RevokedContent> {
        val point = GeoPoint.create(52.52, 13.41).value()
        val playlist = PlaylistInput("Revocation playlist", Visibility.PUBLIC, listOf(track))
        val pin = MusicPinInput("Revocation pin", point, listOf(track), Visibility.PUBLIC)
        val diary = DiaryInput("Revocation diary", LocalDate.of(2026, 11, 29), listOf(track),
            Visibility.PUBLIC, locationName = "Fixture city")
        val stops = listOf("cc010000-0000-4000-8000-000000000002", "cc010000-0000-4000-8000-000000000003")
            .map { JourneyStop(UUID.fromString(it), JourneyStopKind.PLACE) }
        val journey = JourneyInput("Revocation journey", Visibility.PUBLIC, stops)
        return listOf(
            RevokedContent(OfflineEdit.Playlist(playlist), OfflineEdit.Playlist(playlist.copy(visibility = Visibility.PRIVATE))),
            RevokedContent(OfflineEdit.Pin(pin), OfflineEdit.Pin(pin.copy(visibility = Visibility.PRIVATE))),
            RevokedContent(OfflineEdit.Diary(diary), OfflineEdit.Diary(diary.copy(visibility = Visibility.PRIVATE))),
            RevokedContent(OfflineEdit.Journey(journey), OfflineEdit.Delete(ShareKind.JOURNEY)),
        )
    }

    private suspend fun PreparedContentMutations.sendFixture(owner: UUID, id: UUID, edit: OfflineEdit, rev: Long?) {
        val operation = SyncOperation(MutationIdentity(owner, id, UUID.randomUUID(), rev), edit)
        send(operation, prepare(operation).value()).value()
    }

    private fun fixture(): Fixture {
        assumeTrue("Requires the isolated emulator Supabase fixture", arguments.getString("offlineLocal") == "true")
        configuration = Json.decodeFromString(File(context.filesDir, "offline-fixture.json").readText())
        val key = configuration.getValue("key")
        check(key.startsWith("sb_publishable_"))
        return Fixture(key)
    }

    private fun open() = Room.databaseBuilder(context, SoundScapeDatabase::class.java, name).build().also {
        database = it
    }

    private inner class Fixture(key: String) {
        private val config = NetworkConfig("https://$LOCAL_HOST:$LOCAL_PORT/", key)
        private val json = Json { ignoreUnknownKeys = true }
        private val remaining = AtomicInteger()
        @Volatile private var target: String? = null
        @Volatile private var blockedUpload: String? = null
        @Volatile private var delayedReply: ReplyGate? = null
        @Volatile var pendingDeletion = false
        val playlistRequests = CopyOnWriteArrayList<Pair<UUID, String>>()
        private val client = OkHttpClient.Builder().retryOnConnectionFailure(false)
            .followRedirects(false).followSslRedirects(false)
            .addInterceptor(ApiCredentialsInterceptor(config) { error("Expected an explicit credential") })
            .addInterceptor { chain ->
                val original = chain.request()
                check(original.url.host == LOCAL_HOST && original.url.port == LOCAL_PORT)
                val targetName = original.url.encodedPath.substringAfterLast('/')
                if (targetName == "v1-delete-account" && pendingDeletion) {
                    return@addInterceptor okhttp3.Response.Builder().request(original).protocol(Protocol.HTTP_1_1)
                        .code(202).message("Accepted")
                        .body("""{"status":"PENDING"}""".toResponseBody("application/json".toMediaType())).build()
                }
                if (original.method == "POST" && targetName == blockedUpload) {
                    throw InterruptedIOException("Controlled upload failure before sending")
                }
                val destination = original.url.newBuilder().scheme("http")
                if (arguments.getString("offlineLocalReverse") == "true") destination.host("127.0.0.1")
                val request = original.newBuilder().url(destination.build()).build()
                if (targetName == "save_playlist") recordPlaylistRequest(original)
                val response = chain.proceed(request)
                if (targetName == "save_playlist" && response.isSuccessful) holdPlaylistReply()
                if (response.isSuccessful && targetName == target &&
                    remaining.getAndUpdate { (it - 1).coerceAtLeast(0) } > 0
                ) {
                    response.close()
                    throw InterruptedIOException("Controlled response loss after the server committed")
                }
                response
            }.build()
        private val retrofit = Retrofit.Builder().baseUrl(config.url).client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType())).build()
        @Volatile var offline = false
        private val remote = RemoteCall(config, ConnectivityChecker { offline }, NetworkErrorMapper(json))
        private val state = SessionState(object : SessionStorage {
            private var tokenPair: StoredSession? = null
            override fun read() = tokenPair
            override fun write(session: StoredSession?) { tokenPair = session }
        })
        private val authApi = Lazy { retrofit.create(SessionApi::class.java) }
        private val authorization = SessionAuthorization(authApi, remote, state)
        val session = SupabaseProfileSession(authApi, Lazy { retrofit.create(ProfileApi::class.java) },
            remote, state, authorization)
        val playlist = RemotePlaylistReader(Lazy { retrofit.create(PlaylistsApi::class.java) }, remote, session)
        val diary = RemoteMusicDiary(Lazy { retrofit.create(DiaryApi::class.java) }, session, remote)
        val pins = RemoteMusicPins(Lazy { retrofit.create(PinApi::class.java) }, session, remote)
        private val writer = RemoteMediaWriter(Lazy { retrofit.create(MediaWriteApi::class.java) },
            remote, authorization, state) { null }

        suspend fun signIn(actor: String): UUID = session.signIn(
            configuration.getValue("email_$actor"),
            configuration.getValue("password_$actor"),
        ).value().id

        fun drop(rpc: String) { target = rpc; remaining.set(2) }
        fun blockUpload(filename: String?) { blockedUpload = filename }
        fun delayPlaylistReply() = ReplyGate().also { delayedReply = it }

        private fun recordPlaylistRequest(request: okhttp3.Request) {
            val token = checkNotNull(request.header("Authorization")).substringAfter("Bearer ")
            val claims = Json.parseToJsonElement(Base64.getUrlDecoder().decode(token.split('.')[1]).decodeToString())
            val owner = UUID.fromString(claims.jsonObject.getValue("sub").jsonPrimitive.content)
            val body = Buffer().also { checkNotNull(request.body).writeTo(it) }.readUtf8()
            playlistRequests += owner to body
        }

        private fun holdPlaylistReply() {
            val gate = delayedReply ?: return
            delayedReply = null
            gate.committed.countDown()
            check(gate.release.await(25, TimeUnit.SECONDS))
        }

        suspend fun imageAvailable(owner: UUID, photo: UUID): Boolean {
            val result = state.withSession { current ->
                authorization.request(current, retryAuth = false) { credential ->
                    val api = retrofit.create(MediaWriteApi::class.java)
                    remote.execute({ api.readOwned(owner.toString(), "$photo.png", credential) }) { it.close() }
                }
            }
            return result is DomainResult.Success
        }

        fun diaryWithCache(metadata: OfflineMetadata) =
            RemoteMusicDiary(Lazy { retrofit.create(DiaryApi::class.java) }, session, remote, metadata)

        fun metadata(room: SoundScapeDatabase) = OfflineMetadata(room, session, json, clock)
        fun mutations(metadata: OfflineMetadata) = PreparedContentMutations(retrofit, session, remote, json, metadata)
        fun social(metadata: OfflineMetadata) = RemoteSocial(Lazy { retrofit.create(SocialApi::class.java) },
            session, remote, metadata)
        fun account(room: SoundScapeDatabase, files: DiaryDraftPhotoStore, playback: DeletedAccountPlayback) =
            RemoteAccountRepository(authApi, remote, session, json, authorization,
                OfflineAccountData(room, metadata(room), files, playback))

        suspend fun read(item: RevokedContent, metadata: OfflineMetadata): DomainResult<*> = when (item.publicEdit.kind()) {
            ShareKind.PLAYLIST -> RemotePlaylistReader(Lazy { retrofit.create(PlaylistsApi::class.java) },
                remote, session, metadata).get(item.id)
            ShareKind.MUSIC_PIN -> RemoteMusicPins(Lazy { retrofit.create(PinApi::class.java) },
                session, remote, metadata).get(item.id)
            ShareKind.TRAVEL_EVENT -> RemoteMusicDiary(Lazy { retrofit.create(DiaryApi::class.java) },
                session, remote, metadata).get(item.id)
            ShareKind.JOURNEY -> RemoteMusicJourneys(Lazy { retrofit.create(JourneyApi::class.java) },
                session, remote, metadata).get(item.id)
            ShareKind.PROFILE -> error("No profile fixture")
        }

        fun engine(
            room: SoundScapeDatabase,
            outbox: RoomSyncOutbox,
            files: DiaryDraftPhotoStore = DiaryDraftPhotoStore(context, room.diaryDraftDao()),
        ): OfflineSyncEngine {
            val metadata = OfflineMetadata(room, session, json, clock)
            return OfflineSyncEngine(session, outbox, PreparedContentMutations(retrofit, session, remote, json, metadata),
                QueuedContentPhotos(files, writer, outbox))
        }
    }

    private fun <T> DomainResult<T>.value(): T = when (this) {
        is DomainResult.Success -> value
        is DomainResult.Failure -> throw AssertionError("Expected a successful local fixture call, got $error")
    }

    private class ReplyGate {
        val committed = CountDownLatch(1)
        val release = CountDownLatch(1)
    }

    private data class RevokedContent(
        val publicEdit: OfflineEdit, val revokeEdit: OfflineEdit, val id: UUID = UUID.randomUUID(),
    )

    private class FixtureClock : Clock() {
        private var time = Instant.now()
        override fun instant(): Instant = time
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = Clock.fixed(time, zone)
        fun advance() { time = time.plusSeconds(120) }
    }
}
