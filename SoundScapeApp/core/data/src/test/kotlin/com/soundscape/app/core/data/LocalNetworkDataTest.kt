package com.soundscape.app.core.data

import com.soundscape.app.core.domain.model.AccountSession
import com.soundscape.app.core.domain.model.DiaryInput
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.EmailVerificationProof
import com.soundscape.app.core.domain.model.EmailVerificationPurpose
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.JourneyInput
import com.soundscape.app.core.domain.model.JourneyStop
import com.soundscape.app.core.domain.model.JourneyStopKind
import com.soundscape.app.core.domain.model.MusicPinInput
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.PlaylistInput
import com.soundscape.app.core.domain.model.PlaybackSource
import com.soundscape.app.core.domain.model.ShareKind
import com.soundscape.app.core.domain.model.ShareLookup
import com.soundscape.app.core.domain.model.ShareTarget
import com.soundscape.app.core.domain.model.SocialKind
import com.soundscape.app.core.domain.model.SocialTarget
import com.soundscape.app.core.domain.model.RegistrationStatus
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.network.ApiCredentialsInterceptor
import com.soundscape.app.core.network.ConnectivityChecker
import com.soundscape.app.core.network.DiaryApi
import com.soundscape.app.core.network.JourneyApi
import com.soundscape.app.core.network.MapContentApi
import com.soundscape.app.core.network.PinApi
import com.soundscape.app.core.network.PlacesApi
import com.soundscape.app.core.network.PlaylistGenerationApi
import com.soundscape.app.core.network.PlaylistLibraryApi
import com.soundscape.app.core.network.PlaylistsApi
import com.soundscape.app.core.network.ResolveTrackApi
import com.soundscape.app.core.network.ShareApi
import com.soundscape.app.core.network.SocialApi
import com.soundscape.app.core.network.TracksApi
import com.soundscape.app.core.network.NetworkConfig
import com.soundscape.app.core.network.ProfileApi
import com.soundscape.app.core.network.SessionApi
import dagger.Lazy
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** Opt-in acceptance against the dedicated loopback stack on 55321 and Mailpit on 55324. */
class LocalNetworkDataTest {
    @Test fun signupPendingConfirmation() {
        val key = localKey()
        runBlocking {
            val client = Client(key)
            val email = "registration-${UUID.randomUUID()}@example.test"
            val result = client.account.register(email, UUID.randomUUID().toString())
            assertEquals(RegistrationStatus.CONFIRMATION_REQUIRED, result.success())
            assertTrue(client.account.session.value is AccountSession.Guest)
            assertTrue(mailToken(email).isNotEmpty())
        }
    }

    @Test fun `real Auth Mailpit PostgREST and RLS with two isolated client sessions`() {
        val key = localKey()
        runBlocking {
            val first = Client(key)
            val second = Client(key)
            val guest = Client(key)
            val owner = first.registerByEmail()
            val otherOwner = second.registerByEmail()
            assertEquals(owner, first.account.currentUser().success()?.id)
            assertTrue(first.account.refresh().success() is AccountSession.Active)
            val id = UUID.randomUUID()
            val input = DiaryInput(
                "Local QA entry", LocalDate.of(2026, 11, 28), listOf(FIXTURE_TRACK),
                visibility = Visibility.PUBLIC, locationName = "Local QA City",
            )
            val create = MutationIdentity(owner, id, UUID.randomUUID())
            val added = first.diary.save(create, input).success()
            assertEquals(Visibility.PUBLIC, added.visibility)
            assertEquals(added, first.diary.save(create, input).success())
            val update = MutationIdentity(owner, id, UUID.randomUUID(), added.revision)
            val changed = input.copy(title = "Updated on the local backend", visibility = null)
            val edited = first.diary.save(update, changed).success()
            assertEquals(Visibility.PUBLIC, edited.visibility)
            assertEquals(edited, guest.diary.get(id).success())
            assertEquals(edited, second.diary.get(id).success())
            val privateWrite = MutationIdentity(owner, id, UUID.randomUUID(), edited.revision)
            val privateEntry = first.diary.save(privateWrite, changed.copy(visibility = Visibility.PRIVATE)).success()
            assertEquals(Visibility.PRIVATE, privateEntry.visibility)
            assertEquals(DomainError.NotFound, (guest.diary.get(id) as DomainResult.Failure).error)
            assertEquals(DomainError.NotFound, (second.diary.get(id) as DomainResult.Failure).error)
            val delete = MutationIdentity(owner, id, UUID.randomUUID(), privateEntry.revision)
            assertEquals(Unit, first.diary.delete(delete).success())
            assertEquals(DomainError.NotFound, (first.diary.get(id) as DomainResult.Failure).error)
            verifyContent(first, second, guest, owner, otherOwner)
            assertEquals(Unit, first.account.logout().success())
            assertNull(first.account.currentUser().success())
        }
    }

    @Test fun `guest resolves an exact published place and the nearby page from SQL`() {
        val key = localKey()
        runBlocking {
            val guest = Client(key)
            val city = guest.places.getPlace(FIXTURE_CITY).success()
            assertEquals("NETWORK-DATA local city", city.title)
            assertEquals(52.52, city.coordinates.latitude, 0.001)
            assertEquals(13.41, city.coordinates.longitude, 0.001)
            assertTrue(guest.places.getNearby(city.coordinates, 1000, PageRequest()).success().items
                .any { it.id == FIXTURE_CITY })
            assertEquals(DomainError.NotFound,
                (guest.places.getPlace(UUID.randomUUID()) as DomainResult.Failure).error)
        }
    }

    private suspend fun verifyContent(first: Client, second: Client, guest: Client, owner: UUID, otherOwner: UUID) {
        val playlist = first.playlists.save(
            MutationIdentity(owner, UUID.randomUUID(), UUID.randomUUID()),
            PlaylistInput("Local playlist", Visibility.PUBLIC, listOf(FIXTURE_TRACK, FIXTURE_TRACK)),
        ).success()
        assertEquals(listOf(FIXTURE_TRACK, FIXTURE_TRACK),
            guest.playlists.get(playlist.id).success().items.map { it.track.id })
        val target = SocialTarget(SocialKind.PLAYLIST_LIKE, playlist.id)
        assertTrue(first.social.set(target, true).success().active)
        val guestLike = guest.social.read(target).success()
        assertEquals(false, guestLike.active)
        assertEquals(1L, guestLike.count)
        val selfCopy = first.social.copyPlaylist(playlist.id, UUID.randomUUID(), UUID.randomUUID())
        assertEquals(DomainError.NotFound, (selfCopy as DomainResult.Failure).error)
        val copy = second.social.copyPlaylist(playlist.id, UUID.randomUUID(), UUID.randomUUID()).success().playlist
        assertEquals(Visibility.PRIVATE, copy.visibility)
        assertEquals(otherOwner, copy.ownerId)
        assertEquals(DomainError.NotFound, (guest.playlists.get(copy.id) as DomainResult.Failure).error)
        verifySharing(second, guest, copy.id, otherOwner)

        val city = guest.places.getPlace(FIXTURE_CITY).success()
        val pin = first.pins.save(
            MutationIdentity(owner, UUID.randomUUID(), UUID.randomUUID()),
            MusicPinInput("Private test pin", city.coordinates, listOf(FIXTURE_TRACK), Visibility.PRIVATE),
        ).success()
        assertEquals(pin, first.pins.get(pin.id).success())
        assertEquals(DomainError.NotFound, (guest.pins.get(pin.id) as DomainResult.Failure).error)
        val pinEdit = MutationIdentity(owner, pin.id, UUID.randomUUID(), pin.revision)
        first.pins.save(pinEdit, MusicPinInput(pin.title, city.coordinates, pin.trackIds, Visibility.PUBLIC)).success()
        val stops = listOf(JourneyStop(city.id, JourneyStopKind.PLACE), JourneyStop(pin.id, JourneyStopKind.PIN))
        val journey = first.journeys.save(
            MutationIdentity(owner, UUID.randomUUID(), UUID.randomUUID()),
            JourneyInput("Local route", Visibility.PUBLIC, stops, playlist.id),
        ).success()
        val published = guest.journeys.get(journey.id).success()
        assertEquals(stops, published.stops)
        assertEquals(64000L, published.route?.totalDuration?.inWholeMilliseconds)
        assertTrue(published.route?.canGenerate == true)
        val source = guest.source.resolve(FIXTURE_TRACK).success() as PlaybackSource.External
        assertEquals("BANDCAMP", source.provider)
    }

    private suspend fun verifySharing(owner: Client, guest: Client, playlistId: UUID, ownerId: UUID) {
        val existing = owner.playlists.get(playlistId).success()
        val update = MutationIdentity(ownerId, playlistId, UUID.randomUUID(), existing.revision)
        val input = PlaylistInput(existing.title, Visibility.UNLISTED, listOf(FIXTURE_TRACK))
        owner.playlists.save(update, input).success()
        val target = ShareTarget(ShareKind.PLAYLIST, playlistId)
        val created = owner.shares.create(target).success()
        val token = created.routePath.substringAfter('#')
        assertEquals(target, guest.shares.open(ShareLookup.Target(target, token)).success().target)
        val publicRead = guest.shares.open(ShareLookup.Target(target))
        assertEquals(DomainError.NotFound, (publicRead as DomainResult.Failure).error)
        owner.shares.revoke(created.metadata.id).success()
        assertEquals(DomainError.NotFound, (guest.shares.open(ShareLookup.Token(token)) as DomainResult.Failure).error)
    }

    internal class Client(key: String) {
        private val config = NetworkConfig("https://localhost:55321/", key)
        private val http = OkHttpClient.Builder().retryOnConnectionFailure(false)
            .followRedirects(false).followSslRedirects(false)
            .addInterceptor(ApiCredentialsInterceptor(config) { error("An explicit credential is required") })
            .addInterceptor { chain ->
                val request = chain.request()
                check(request.url.host == "localhost" && request.url.port == 55321)
                // Only this opt-in fixture translates the fixed loopback endpoint to HTTP.
                chain.proceed(request.newBuilder().url(request.url.newBuilder().scheme("http").build()).build())
            }.build()
        private val retrofit = Retrofit.Builder().baseUrl(config.url).client(http)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType())).build()
        internal val remote = RemoteCall(config, ConnectivityChecker { false }, NetworkErrorMapper(json))
        private val authApi = Lazy { retrofit.create(SessionApi::class.java) }
        internal val state = SessionState(object : SessionStorage {
            private var session: StoredSession? = null
            override fun read() = session
            override fun write(session: StoredSession?) { this.session = session }
        })
        internal val authorization = SessionAuthorization(authApi, remote, state)
        internal val profiles = Lazy { retrofit.create(ProfileApi::class.java) }
        internal val session = SupabaseProfileSession(authApi, profiles, remote, state, authorization)
        val account = RemoteAccountRepository(authApi, remote, session, json, authorization)
        val recovery = SupabasePasswordRecovery(authApi, remote, state)
        val diary = RemoteMusicDiary(api(DiaryApi::class.java), session, remote)
        val pins = RemoteMusicPins(api(PinApi::class.java), session, remote)
        private val reader = RemotePlaylistReader(api(PlaylistsApi::class.java), remote, session)
        internal val generation = api(PlaylistGenerationApi::class.java)
        val playlists = RemotePlaylistLibrary(api(PlaylistLibraryApi::class.java), generation, reader, remote, session)
        val social = RemoteSocial(api(SocialApi::class.java), session, remote)
        val shares = RemoteShares(api(ShareApi::class.java), session, remote)
        val journeys = RemoteMusicJourneys(api(JourneyApi::class.java), session, remote)
        val source = RemotePlaybackSourceResolver(api(ResolveTrackApi::class.java), remote, session)
        private val tracks = RemoteTrackCatalog(
            RemoteTrackSearcher(api(TracksApi::class.java), remote),
            RemotePlaylistGeneration(generation, remote, session),
            source,
        )
        val places = RemoteMusicPlaces(
            api(MapContentApi::class.java), remote,
            RemoteVisiblePlacesReader(api(PlacesApi::class.java), remote), reader, pins, tracks,
        )

        internal fun <T : Any> api(type: Class<T>): Lazy<T> = Lazy { retrofit.create(type) }

        suspend fun registerByEmail(
            email: String = "network-data-${UUID.randomUUID()}@example.com",
            password: String = "${UUID.randomUUID()}-Synthetic1",
        ): UUID {
            assertEquals(RegistrationStatus.CONFIRMATION_REQUIRED, account.register(email, password).success())
            val proof = EmailVerificationProof.LinkHash(mailToken(email))
            val verified = account.verifyEmail(EmailVerificationPurpose.SIGN_UP, proof)
                .success() as AccountSession.Active
            assertEquals(verified.userId, account.signIn(email, password).success().id)
            return verified.userId
        }
    }

    internal companion object {
        val FIXTURE_TRACK = UUID.fromString("11119876-1111-4111-8111-111111111111")
        val FIXTURE_CITY = UUID.fromString("11119876-2222-4222-8222-222222222222")

        fun localKey(): String {
            val key = System.getenv("SS_NETWORK_DATA_QA_KEY")
            assumeTrue(System.getenv("SS_NETWORK_DATA_QA") == "1" && key?.startsWith("sb_publishable_") == true)
            return requireNotNull(key)
        }

        val json = Json { ignoreUnknownKeys = true }
        val mailClient = OkHttpClient.Builder().followRedirects(false).build()
        val tokenPattern = Regex("token=([a-zA-Z0-9_-]{20,})")

        suspend fun mailToken(recipient: String, purpose: String = "signup"): String {
            repeat(20) {
                val list = mailGet("/api/v1/messages")
                val message = list.getValue("messages").jsonArray.find { entry ->
                    val subject = entry.jsonObject["Subject"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    (purpose != "recovery" || subject.contains("reset", ignoreCase = true)) &&
                        entry.jsonObject["To"]?.jsonArray.orEmpty().any {
                        it.jsonObject["Address"]?.jsonPrimitive?.contentOrNull == recipient
                    }
                }
                if (message != null) {
                    val id = message.jsonObject.getValue("ID").jsonPrimitive.content
                    require(id.matches(Regex("[a-zA-Z0-9-]+")))
                    val detail = mailGet("/api/v1/message/$id")
                    val pattern = if (purpose == "recovery") Regex("(?<![0-9])([0-9]{6})(?![0-9])") else tokenPattern
                    val token = sequenceOf("Text", "HTML").mapNotNull { detail[it]?.jsonPrimitive?.contentOrNull }
                        .mapNotNull { pattern.find(it)?.groupValues?.get(1) }.firstOrNull()
                    return requireNotNull(token) { "Local mail did not include a confirmation token" }
                }
                delay(250)
            }
            error("Local Mailpit did not receive a confirmation email")
        }

        suspend fun mailGet(path: String) = withContext(Dispatchers.IO) {
            val request = Request.Builder().url("http://localhost:55324$path").build()
            mailClient.newCall(request).execute().use {
                check(it.isSuccessful) { "Mailpit returned HTTP ${it.code}" }
                json.parseToJsonElement(requireNotNull(it.body).string()).jsonObject
            }
        }

        fun <T> DomainResult<T>.success(): T = when (this) {
            is DomainResult.Success -> value
            is DomainResult.Failure -> error("Unexpected local adapter failure $error, request $requestId")
        }
    }
}
