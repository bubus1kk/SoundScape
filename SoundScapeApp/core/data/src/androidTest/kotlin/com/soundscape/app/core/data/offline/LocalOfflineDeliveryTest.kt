package com.soundscape.app.core.data.offline

import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.data.NetworkErrorMapper
import com.soundscape.app.core.data.RemoteCall
import com.soundscape.app.core.data.RemoteAccountRepository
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
import com.soundscape.app.core.domain.model.JourneyInput
import com.soundscape.app.core.domain.model.JourneyStop
import com.soundscape.app.core.domain.model.JourneyStopKind
import com.soundscape.app.core.domain.model.ListeningEvent
import com.soundscape.app.core.domain.model.LocalAccountScope
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.MusicPinInput
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.data.RemotePlaylistLibrary
import com.soundscape.app.core.network.PlaylistLibraryApi
import com.soundscape.app.core.network.PlaylistGenerationApi
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.ShareKind
import com.soundscape.app.core.domain.model.SocialKind
import com.soundscape.app.core.domain.model.SocialTarget
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.network.ApiCredentialsInterceptor
import com.soundscape.app.core.network.ConnectivityChecker
import com.soundscape.app.core.network.DiaryApi
import com.soundscape.app.core.network.JourneyApi
import com.soundscape.app.core.network.NetworkConfig
import com.soundscape.app.core.network.PinApi
import com.soundscape.app.core.network.PlaylistsApi
import com.soundscape.app.core.network.ProfileApi
import com.soundscape.app.core.network.SessionApi
import com.soundscape.app.core.network.SocialApi
import dagger.Lazy
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.ResponseBody.Companion.toResponseBody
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
        fun deletion(revision: Long) = MutationIdentity(account, id, UUID.randomUUID(), revision)
        val edited = diary.update(id, saved.revision, input.copy(title = "SS17 updated")).value()
        assertTrue(diary.delete(deletion(saved.revision)) is DomainResult.Failure)
        assertEquals(edited, diary.get(id).value())
        diary.delete(deletion(edited.revision)).value()
        assertTrue(diary.get(id) is DomainResult.Failure)
        fixture.offline = true
        assertTrue(diary.get(id) is DomainResult.Failure)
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
        items.forEach { item -> fixture.sendFixture(a, item, null) }
        fixture.session.signOut()
        fixture.signIn("b")
        items.forEach { assertTrue(fixture.read(it, metadata) is DomainResult.Success) }
        social.set(SocialTarget(SocialKind.SAVED_PLAYLIST, link.id), true).value()
        assertEquals(1, social.savedPlaylists(page).value().items.size)
        fixture.session.signOut()
        fixture.signIn("a")
        items.forEach { item -> fixture.sendFixture(a, item, 1) }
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
        drafts.save(DiaryDraftScope.Account(a), diaryId, input, null).value()
        seedAccountPartition(room, a, track)
        fixture.session.signOut()
        val b = fixture.signIn("b")
        seedAccountPartition(room, b, track)
        assertTrue(drafts.get(DiaryDraftScope.Account(b), diaryId).value() == null)
        fixture.session.signOut()
        assertEquals(a, fixture.signIn("delete"))
        assertTrue(files.directory.listFiles().orEmpty().any { it.name.contains(photo.toString()) })

        val retired = mutableListOf<UUID>()
        val account = fixture.account(room, files) { retired += it }
        fixture.pendingDeletion = true
        assertEquals(AccountDeletionStatus.PENDING, account.deleteAccount().value())
        assertEquals(null, fixture.session.accountId.value)
        assertTrue(retired.isEmpty())
        assertNotNull(drafts.get(DiaryDraftScope.Account(a), diaryId).value())
        fixture.pendingDeletion = false
        assertEquals(a, fixture.signIn("delete"))
        assertEquals(AccountDeletionStatus.DELETED, account.deleteAccount().value())
        assertEquals(listOf(a), retired)
        assertEquals(null, fixture.session.accountId.value)
        assertEquals(null, drafts.get(DiaryDraftScope.Account(a), diaryId).value())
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
            RevokedContent(ShareKind.PLAYLIST, playlist, playlist.copy(visibility = Visibility.PRIVATE)),
            RevokedContent(ShareKind.MUSIC_PIN, pin, pin.copy(visibility = Visibility.PRIVATE)),
            RevokedContent(ShareKind.TRAVEL_EVENT, diary, diary.copy(visibility = Visibility.PRIVATE)),
            RevokedContent(ShareKind.JOURNEY, journey, null),
        )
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
        @Volatile var pendingDeletion = false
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
                val destination = original.url.newBuilder().scheme("http")
                if (arguments.getString("offlineLocalReverse") == "true") destination.host("127.0.0.1")
                val request = original.newBuilder().url(destination.build()).build()
                chain.proceed(request)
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
        suspend fun signIn(actor: String): UUID = session.signIn(
            configuration.getValue("email_$actor"),
            configuration.getValue("password_$actor"),
        ).value().id

        fun diaryWithCache(metadata: OfflineMetadata) =
            RemoteMusicDiary(Lazy { retrofit.create(DiaryApi::class.java) }, session, remote, metadata)

        fun metadata(room: SoundScapeDatabase) = OfflineMetadata(room, session, json, clock)
        fun social(metadata: OfflineMetadata) = RemoteSocial(Lazy { retrofit.create(SocialApi::class.java) },
            session, remote, metadata)
        fun account(room: SoundScapeDatabase, files: DiaryDraftPhotoStore, playback: DeletedAccountPlayback) =
            RemoteAccountRepository(authApi, remote, session, json, authorization,
                OfflineAccountData(room, metadata(room), files, playback))

        suspend fun read(item: RevokedContent, metadata: OfflineMetadata): DomainResult<*> = when (item.kind) {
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

        suspend fun sendFixture(owner: UUID, item: RevokedContent, revision: Long?) {
            val identity = MutationIdentity(owner, item.id, UUID.randomUUID(), revision)
            when (val input = if (revision == null) item.publicEdit else item.revokeEdit) {
                is PlaylistInput -> RemotePlaylistLibrary(Lazy { retrofit.create(PlaylistLibraryApi::class.java) },
                    Lazy { retrofit.create(PlaylistGenerationApi::class.java) }, playlist, remote, session)
                    .save(identity, input).value()
                is MusicPinInput -> pins.save(identity, input).value()
                is DiaryInput -> diary.save(identity, input).value()
                else -> {
                    val journeys = RemoteMusicJourneys(Lazy { retrofit.create(JourneyApi::class.java) }, session, remote)
                    if (input is JourneyInput) journeys.save(identity, input).value() else journeys.delete(identity).value()
                }
            }
        }
    }

    private fun <T> DomainResult<T>.value(): T = when (this) {
        is DomainResult.Success -> value
        is DomainResult.Failure -> throw AssertionError("Expected a successful local fixture call, got $error")
    }

    private data class RevokedContent(
        val kind: ShareKind, val publicEdit: Any, val revokeEdit: Any?, val id: UUID = UUID.randomUUID(),
    )

    private class FixtureClock : Clock() {
        private var time = Instant.now()
        override fun instant(): Instant = time
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = Clock.fixed(time, zone)
    }
}
