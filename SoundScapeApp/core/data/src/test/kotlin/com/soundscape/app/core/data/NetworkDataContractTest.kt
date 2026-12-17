package com.soundscape.app.core.data

import com.soundscape.app.core.domain.model.AccountDeletionStatus
import com.soundscape.app.core.domain.model.AccountSession
import com.soundscape.app.core.domain.model.DiaryEntry
import com.soundscape.app.core.domain.model.DiaryInput
import com.soundscape.app.core.domain.model.DomainError
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.domain.model.TrackAvailability
import com.soundscape.app.core.domain.model.PageRequest
import com.soundscape.app.core.domain.model.MapPlaceKind
import com.soundscape.app.core.domain.model.GeoPoint
import com.soundscape.app.core.domain.model.EmailVerificationProof
import com.soundscape.app.core.domain.model.EmailVerificationPurpose
import com.soundscape.app.core.domain.model.GenerationOptions
import com.soundscape.app.core.domain.model.GenerationRequest
import com.soundscape.app.core.domain.model.JourneyStop
import com.soundscape.app.core.domain.model.JourneyStopKind
import com.soundscape.app.core.domain.model.RegistrationStatus
import com.soundscape.app.core.domain.repository.SearchPlaceKind
import com.soundscape.app.core.domain.model.MutationIdentity
import com.soundscape.app.core.domain.model.ShareKind
import com.soundscape.app.core.domain.model.ShareLookup
import com.soundscape.app.core.domain.model.ShareTarget
import com.soundscape.app.core.domain.model.Visibility
import com.soundscape.app.core.network.ApiCredentialsInterceptor
import com.soundscape.app.core.network.ConnectivityChecker
import com.soundscape.app.core.network.ResolveTrackApi
import com.soundscape.app.core.network.TracksApi
import com.soundscape.app.core.network.PinApi
import com.soundscape.app.core.network.PlaylistsApi
import com.soundscape.app.core.network.PlacesApi
import com.soundscape.app.core.network.MapContentApi
import com.soundscape.app.core.network.DiaryApi
import com.soundscape.app.core.network.PhotoGalleryApi
import com.soundscape.app.core.domain.repository.PhotoGalleryType
import com.soundscape.app.core.network.GlobalSearchApi
import com.soundscape.app.core.network.GlobalSearchRequestDto
import com.soundscape.app.core.network.JourneyApi
import com.soundscape.app.core.network.PlaylistGenerationApi
import com.soundscape.app.core.network.NetworkConfig
import com.soundscape.app.core.network.ProfileApi
import com.soundscape.app.core.network.SessionApi
import com.soundscape.app.core.network.ShareApi
import dagger.Lazy
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.SECONDS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import kotlin.time.Duration.Companion.seconds
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class NetworkDataContractTest {
    @Test fun `expired concurrent requests share a single refresh and rotate both tokens`() = runTest {
        Fixture(expired = true).use { f ->
            f.server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    if (request.path == REFRESH_ROUTE) json(f.tokens(OWNER, "next", "next-refresh"))
                    else json(f.diary())
            }
            val results = List(4) { async { f.diary.get(ITEM) } }.awaitAll()
            assertTrue(results.all { it is DomainResult.Success })
            val requests = List(5) { f.request() }
            assertEquals(1, requests.count { it.path == REFRESH_ROUTE })
            assertEquals("""{"refresh_token":"refresh-a"}""", requests.first().body.readUtf8())
            assertNull(requests.first().getHeader("Authorization"))
            requests.drop(1).forEach { assertEquals("Bearer next", it.getHeader("Authorization")) }
            assertEquals("next-refresh", f.memory.session?.refresh)
        }
    }

    @Test fun `logout during refresh clears local tokens before the late response`() = runTest {
        Fixture(expired = true).use { f ->
            val release = CountDownLatch(1)
            f.server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                    REFRESH_ROUTE -> {
                        release.await(5, SECONDS)
                        json(f.tokens(OWNER, "late", "late-refresh"))
                    }
                    "/auth/v1/logout?scope=local" -> MockResponse().setResponseCode(204)
                    else -> json("{}", 500)
                }
            }
            val pending = async { f.diary.get(ITEM) }
            try {
                assertEquals(REFRESH_ROUTE, f.request().path)
                assertEquals(DomainResult.Success(Unit), f.account.logout())
                assertEquals(AccountSession.Guest, f.account.session.value)
                assertNull(f.memory.session)
            } finally {
                release.countDown()
            }
            assertEquals(DomainResult.Failure(DomainError.Unauthenticated), pending.await())
            assertNull(f.memory.session)
            assertEquals(2, f.server.requestCount)
        }
    }

    @Test fun `password grant sends exact password and publishes only a validated profile`() = runTest {
        Fixture().use { f ->
            f.server.enqueue(json(f.tokens(OTHER, "access-b", "refresh-b")))
            f.server.enqueue(json(f.profile(OTHER)))
            val result = f.account.signIn("second@example.test", " x ")
            assertEquals(OTHER, (result as DomainResult.Success).value.id)
            val grant = f.request()
            assertEquals("POST", grant.method)
            assertEquals("/auth/v1/token?grant_type=password", grant.path)
            assertEquals("sb_publishable_fixture", grant.getHeader("apikey"))
            assertNull(grant.getHeader("Authorization"))
            assertEquals("""{"email":"second@example.test","password":" x "}""", grant.body.readUtf8())
            assertEquals("Bearer access-b", f.request().getHeader("Authorization"))
            assertEquals(AccountSession.Active(OTHER), f.account.session.value)
            assertEquals(OTHER, f.memory.session?.id)
        }
    }

    @Test fun `password grant failures leave guest state and preserve typed errors`() = runTest {
        Fixture(guest = true).use { f ->
            val failures = listOf(
                json("""{"error_code":"invalid_credentials"}""", 400) to DomainError.InvalidCredentials,
                json("""{"error_code":"email_not_confirmed"}""", 400) to DomainError.EmailNotConfirmed,
                json("{}", 429).setHeader("Retry-After", "90") to DomainError.RateLimited(90.seconds),
                json("{}", 503) to DomainError.Server,
                json("""{"access_token":"unexpected"}""") to DomainError.Unexpected,
            )
            for ((response, error) in failures) {
                f.server.enqueue(response)
                assertEquals(error, (f.account.signIn("a@example.test", "x") as DomainResult.Failure).error)
                assertEquals(AccountSession.Guest, f.account.session.value)
                assertNull(f.memory.session)
            }
            assertEquals(failures.size, f.server.requestCount)
        }
    }

    @Test fun `wrong profile identity cannot install new credentials`() = runTest {
        Fixture().use { f ->
            f.server.enqueue(json(f.tokens(OTHER, "access-b", "refresh-b")))
            f.server.enqueue(json(f.profile(OWNER)))
            val result = f.account.signIn("second@example.test", "x")
            assertEquals(DomainResult.Failure(DomainError.SignInProfileUnavailable), result)
            assertEquals(AccountSession.Active(OWNER), f.account.session.value)
            assertEquals(OWNER, f.memory.session?.id)
        }
    }

    @Test fun `logout while sign-in reads a profile invalidates the password grant`() = runTest {
        Fixture(guest = true).use { f ->
            val release = CountDownLatch(1)
            f.server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                    "/auth/v1/token?grant_type=password" -> json(f.tokens(OTHER, "access-b", "refresh-b"))
                    "/rest/v1/rpc/get_my_profile" -> {
                        release.await(5, SECONDS)
                        json(f.profile(OTHER))
                    }
                    else -> json("{}", 500)
                }
            }
            val pending = async { f.account.signIn("second@example.test", "x") }
            try {
                assertEquals("/auth/v1/token?grant_type=password", f.request().path)
                assertEquals("/rest/v1/rpc/get_my_profile", f.request().path)
                assertEquals(AccountSession.Guest, f.account.session.value)
                assertEquals(DomainResult.Success(Unit), f.account.logout())
            } finally {
                release.countDown()
            }
            assertEquals(DomainResult.Failure(DomainError.Unauthenticated), pending.await())
            assertEquals(AccountSession.Guest, f.account.session.value)
            assertNull(f.memory.session)
        }
    }

    @Test fun `late authorization rejection does not retry a mutation as another account`() = runTest {
        Fixture().use { f ->
            val release = CountDownLatch(1)
            f.server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                    SAVE_DIARY -> {
                        release.await(5, SECONDS)
                        json("""{"code":"PT401","message":"AUTH_REQUIRED"}""", 401)
                    }
                    "/auth/v1/token?grant_type=password" -> json(f.tokens(OTHER, "access-b", "refresh-b"))
                    "/rest/v1/rpc/get_my_profile" -> json(f.profile(OTHER))
                    else -> json("{}", 500)
                }
            }
            val pending = async { f.diary.save(MUTATION, INPUT.copy(visibility = Visibility.PUBLIC)) }
            try {
                val write = f.request()
                assertEquals(SAVE_DIARY, write.path)
                assertEquals("Bearer access-a", write.getHeader("Authorization"))
                assertTrue(f.account.signIn("second@example.test", "synthetic") is DomainResult.Success)
            } finally {
                release.countDown()
            }
            assertEquals(DomainResult.Failure(DomainError.Unauthenticated), pending.await())
            assertEquals(OTHER, f.memory.session?.id)
            assertEquals(3, f.server.requestCount)
        }
    }

    @Test fun diaryPrivateCreationReopenEditAndRevisionCheckedDeletion() = runTest {
        Fixture().use { f ->
            val initial = f.diary(1).replace("PUBLIC", "PRIVATE")
            val changed = f.diary(2).replace("PUBLIC", "PRIVATE").replace("Diary", "Edited")
            listOf(initial, initial, changed, changed).forEach { f.server.enqueue(json(it)) }
            f.server.enqueue(json("""{"success":true,"id":"$ITEM"}"""))
            val created = f.diary.save(MutationIdentity(OWNER, ITEM, UUID.randomUUID()),
                INPUT.copy(visibility = Visibility.PRIVATE))
            assertEquals(created, f.diary.get(ITEM))
            val edited = f.diary.save(MUTATION.copy(expectedRevision = 1),
                INPUT.copy(title = "Edited", visibility = Visibility.PRIVATE))
            assertEquals(edited, f.diary.get(ITEM))
            assertEquals("Edited", (edited as DomainResult.Success).value.title)
            assertEquals(DomainResult.Success(Unit), f.diary.delete(MUTATION.copy(idempotencyKey = UUID.randomUUID())))
            val create = jsonParser.parseToJsonElement(f.request().body.readUtf8()).jsonObject
            assertEquals("PRIVATE", create.getValue("visibility").jsonPrimitive.content)
            assertEquals("/rest/v1/rpc/get_travel_event", f.request().path)
            val edit = jsonParser.parseToJsonElement(f.request().body.readUtf8()).jsonObject
            assertEquals("1", edit.getValue("expectedRevision").jsonPrimitive.content)
            assertEquals("/rest/v1/rpc/get_travel_event", f.request().path)
            val delete = f.request()
            assertEquals("/rest/v1/rpc/delete_travel_event", delete.path)
            val body = jsonParser.parseToJsonElement(delete.body.readUtf8()).jsonObject
            assertEquals("2", body.getValue("expectedRevision").jsonPrimitive.content)
            assertEquals(ITEM.toString(), body.getValue("id").jsonPrimitive.content)
        }
    }

    @Test fun diaryGalleryOrdersPrivatePhotosAndRejectsOtherParents() = runTest {
        Fixture().use { f ->
            val gallery = RemotePhotoGalleryReader(f.api(PhotoGalleryApi::class.java), f.shares, f.session, f.remote)
            val row = """[{"id":"$ITEM","photos":[{"id":"$KEY","position":2},{"id":"$TRACK","position":1}]}]"""
            f.server.enqueue(json(row))
            f.server.enqueue(json(row.replace(ITEM.toString(), OTHER.toString())))
            f.server.enqueue(json("[]"))
            val result = gallery.read(PhotoGalleryType.EVENT, ITEM) as DomainResult.Success
            assertEquals(listOf(TRACK, KEY), result.value.map { it.photoId })
            assertTrue(gallery.read(PhotoGalleryType.EVENT, ITEM) is DomainResult.Failure)
            assertEquals(DomainResult.Failure(DomainError.NotFound), gallery.read(PhotoGalleryType.EVENT, ITEM))
        }
    }

    @Test fun `diary preserves prior visibility and replays the same key and body after refresh and disconnect`() =
        runTest {
            Fixture().use { f ->
                f.server.enqueue(json(f.diary(revision = 2)))
                f.server.enqueue(json("""{"code":"PT401","message":"AUTH_REQUIRED"}""", 401))
                f.server.enqueue(json(f.tokens(OWNER, "next", "next-refresh")))
                f.server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
                f.server.enqueue(json(f.diary(revision = 3)))
                val result = f.diary.save(MUTATION, INPUT) as DomainResult.Success<DiaryEntry>
                assertEquals(Visibility.PUBLIC, result.value.visibility)
                assertEquals(3L, result.value.revision)
                assertEquals("/rest/v1/rpc/get_travel_event", f.request().path)
                val original = f.request()
                assertEquals(REFRESH_ROUTE, f.request().path)
                val body = original.body.readUtf8()
                repeat(2) {
                    val retry = f.request()
                    assertEquals(SAVE_DIARY, retry.path)
                    assertEquals("Bearer next", retry.getHeader("Authorization"))
                    assertEquals(body, retry.body.readUtf8())
                }
                val json = jsonParser.parseToJsonElement(body).jsonObject
                assertEquals("PUBLIC", json.getValue("visibility").jsonPrimitive.content)
                assertEquals(KEY.toString(), json.getValue("idempotencyKey").jsonPrimitive.content)
                assertEquals("2", json.getValue("expectedRevision").jsonPrimitive.content)
            }
        }

    @Test fun `version and idempotency errors remain distinct and retain the safe correlation ID`() = runTest {
        Fixture().use { f ->
            val requestId = UUID.randomUUID().toString()
            val cases = listOf(
                "VERSION_CONFLICT" to DomainError.RevisionMismatch(expected = 2),
                "IDEMPOTENCY_KEY_REUSED" to DomainError.IdempotencyConflict(KEY),
            )
            for ((code, error) in cases) {
                f.server.enqueue(json("""{"code":"PT409","message":"$code"}""", 409)
                    .setHeader("x-request-id", requestId))
                assertEquals(DomainResult.Failure(error, requestId),
                    f.diary.save(MUTATION, INPUT.copy(visibility = Visibility.PRIVATE)))
            }
        }
    }

    @Test fun `pending account deletion is recognized and signs out the same session`() = runTest {
        Fixture().use { f ->
            f.server.enqueue(json("""{"status":"PENDING"}""", 202))
            assertEquals(DomainResult.Success(AccountDeletionStatus.PENDING), f.account.deleteAccount())
            assertEquals(AccountSession.Guest, f.account.session.value)
            assertNull(f.memory.session)
            val request = f.request()
            assertEquals("/functions/v1/v1-delete-account", request.path)
            assertEquals("Bearer access-a", request.getHeader("Authorization"))
            assertEquals("""{"confirm":true}""", request.body.readUtf8())
        }
    }

    @Test fun `JSON share keeps proof out of URL and produces a token-free opened route`() = runTest {
        Fixture(guest = true).use { f ->
            val token = "synthetic-Proof-0123456789abcdefghij"
            f.server.enqueue(json("""{"objectType":"PLAYLIST","id":"$ITEM","title":"Shared","payload":{}}"""))
            val result = f.shares.open(ShareLookup.Target(ShareTarget(ShareKind.PLAYLIST, ITEM), token))
            val opened = (result as DomainResult.Success).value
            assertEquals("/share/PLAYLIST/$ITEM", opened.routePath)
            val request = f.request()
            assertEquals("/functions/v1/v1-open-share", request.path)
            assertNull(request.getHeader("Authorization"))
            assertEquals("no-store", request.getHeader("Cache-Control"))
            assertEquals(token, jsonParser.parseToJsonElement(request.body.readUtf8())
                .jsonObject.getValue("token").jsonPrimitive.content)
            assertFalse(f.messages.any { token in it })
        }
    }

    @Test fun `journey response keeps duration readiness and ordered stop kinds`() = runTest {
        Fixture(guest = true).use { f ->
            f.server.enqueue(json("""{
                "id":"$ITEM","ownerId":"$OWNER","title":"Route","visibility":"PUBLIC","revision":2,
                "durationMs":123456,"inAppDurationMs":34567,"routeStatus":"READY","canGenerate":false,
                "stops":[{"id":"$TRACK","kind":"PIN","position":2},{"id":"$ITEM","kind":"PLACE","position":1}]
            }"""))
            val journeys = RemoteMusicJourneys(f.api(JourneyApi::class.java), f.session, f.remote)
            val journey = (journeys.get(ITEM) as DomainResult.Success).value
            assertEquals(listOf("PLACE", "PIN"), journey.stops.map { it.kind.name })
            val route = requireNotNull(journey.route)
            assertEquals(123456L, route.totalDuration.inWholeMilliseconds)
            assertEquals(34567L, route.inAppDuration.inWholeMilliseconds)
            assertFalse(route.canGenerate)
        }
    }

    @Test fun signupFailuresKeepGuestSession() = runTest {
        Fixture(guest = true).use { f ->
            val cases = listOf(
                json("""{"error_code":"weak_password"}""", 422) to DomainError.Validation("password", "weak_password"),
                json("""{"error_code":"user_already_exists"}""", 422) to DomainError.Unexpected,
                json("{}", 429).setHeader("Retry-After", "12") to DomainError.RateLimited(12.seconds),
                json("{}", 503) to DomainError.Server,
                json("{}") to DomainError.Unexpected,
            )
            for ((response, error) in cases) {
                f.server.enqueue(response)
                assertEquals(DomainResult.Failure(error), f.account.register("test@example.test", "synthetic"))
                assertEquals(AccountSession.Guest, f.account.session.value)
            }
        }
    }

    @Test fun signupCodeAndResendUsePublicRequests() = runTest {
        Fixture(guest = true).use { f ->
            val email = "test@example.test"
            f.server.enqueue(json("{}"))
            assertEquals(DomainResult.Success(Unit), f.account.resendSignup(email))
            val resend = f.request()
            assertEquals("/auth/v1/resend", resend.path)
            assertNull(resend.getHeader("Authorization"))
            assertEquals("""{"email":"$email","type":"signup"}""", resend.body.readUtf8())
            val proof = EmailVerificationProof.Code(email, "012345")
            val purpose = EmailVerificationPurpose.SIGN_UP
            f.server.enqueue(json("""{"error_code":"otp_expired"}""").setResponseCode(403))
            assertTrue((f.account.verifyEmail(purpose, proof) as DomainResult.Failure).error is DomainError.Validation)
            val verify = f.request()
            assertNull(verify.getHeader("Authorization"))
            assertEquals("""{"type":"email","email":"$email","token":"012345"}""", verify.body.readUtf8())
            for (bad in listOf("{}", f.tokens(OWNER, "", "refresh"), f.tokens(OWNER, "access", ""))) {
                f.server.enqueue(json(bad))
                assertTrue(f.account.verifyEmail(purpose, proof) is DomainResult.Failure)
                assertEquals(AccountSession.Guest, f.account.session.value)
            }
            val valid = f.tokens(OWNER, "access", "refresh").replace(
                """"user":{""", """"user":{"email":"$email",""",
            )
            f.server.enqueue(json(valid.replace(email, "other@example.test")))
            assertTrue(f.account.verifyEmail(purpose, proof) is DomainResult.Failure)
            assertEquals(AccountSession.Guest, f.account.session.value)
            f.server.enqueue(json(valid))
            assertEquals(DomainResult.Success(AccountSession.Active(OWNER)), f.account.verifyEmail(purpose, proof))
        }
    }

    @Test fun `email challenge signup and password recovery use distinct safe request bodies`() = runTest {
        Fixture(guest = true).use { f ->
            f.server.enqueue(json("""{"id":"$OWNER"}"""))
            assertEquals(DomainResult.Success(RegistrationStatus.CONFIRMATION_REQUIRED),
                f.account.register("test@example.test", "synthetic"))
            val signup = f.request()
            assertEquals("/auth/v1/signup", signup.path)
            assertNull(signup.getHeader("Authorization"))
            assertEquals("POST", signup.method)
            assertEquals("""{"email":"test@example.test","password":"synthetic"}""", signup.body.readUtf8())
            f.server.enqueue(json("""{"id":"$OWNER","access_token":"unexpected"}"""))
            assertTrue(f.account.register("test@example.test", "synthetic") is DomainResult.Failure)
            f.request()
            assertTrue(f.account.session.value is AccountSession.Guest)
            f.server.enqueue(MockResponse().setResponseCode(204))
            assertEquals(DomainResult.Success(Unit), f.account.recover("test@example.test"))
            val recover = f.request()
            assertEquals("/auth/v1/recover", recover.path)
            assertEquals("""{"email":"test@example.test"}""", recover.body.readUtf8())

            val result = f.account.verifyEmail(
                EmailVerificationPurpose.RECOVERY, EmailVerificationProof.LinkHash("otp"),
            )
            assertTrue(result is DomainResult.Failure)
            assertEquals(AccountSession.Guest, f.account.session.value)
            assertEquals(3, f.server.requestCount)
        }
    }

    @Test fun recoveryRequestsUseOnlyTheTemporaryCredentialAndKeepTheOrdinaryAccount() = runTest {
        Fixture().use { f ->
            f.session.restore()
            val email = "other@example.test"
            val original = f.memory.session
            val recovery = f.recovery.open(email)
            val tokens = f.tokens(ITEM, "recovery-token", "rotating-refresh").replace(
                """"user":{""", """"user":{"email":"$email",""",
            )
            f.server.enqueue(json("{}"))
            assertEquals(DomainResult.Success(Unit), recovery.sendCode())
            val recover = f.request()
            assertEquals("/auth/v1/recover", recover.path)
            assertNull(recover.getHeader("Authorization"))
            assertEquals("""{"email":"$email"}""", recover.body.readUtf8())
            f.server.enqueue(json("{}", 429).setHeader("Retry-After", "90"))
            assertEquals(DomainResult.Failure(DomainError.RateLimited(90.seconds)), recovery.sendCode())
            assertEquals("/auth/v1/recover", f.request().path)
            f.server.enqueue(json("""{"error_code":"otp_expired"}""", 403))
            assertTrue(recovery.verify("012345") is DomainResult.Failure)
            f.request()
            f.server.enqueue(json(tokens.replace(email, "different@example.test")))
            assertTrue(recovery.verify("012345") is DomainResult.Failure)
            f.request()
            f.server.enqueue(json(tokens))
            assertEquals(DomainResult.Success(Unit), recovery.verify("012345"))
            val verify = f.request()
            assertEquals("/auth/v1/verify", verify.path)
            assertNull(verify.getHeader("Authorization"))
            assertEquals("""{"type":"recovery","email":"$email","token":"012345"}""", verify.body.readUtf8())
            assertEquals(AccountSession.Active(OWNER), f.account.session.value)
            assertTrue(f.memory.session === original)
            assertEquals("access-a", f.session.currentAccessToken())

            f.server.enqueue(json("""{"error_code":"same_password"}""", 422))
            assertEquals(DomainResult.Failure(DomainError.Validation("password", "same_password")),
                recovery.changePassword("new-synthetic"))
            f.request()
            f.server.enqueue(json("""{"id":"$ITEM"}"""))
            f.server.enqueue(json("{}", 503))
            assertEquals(DomainResult.Success(Unit), recovery.changePassword("new-synthetic"))
            val password = f.request()
            assertEquals("PUT", password.method)
            assertEquals("/auth/v1/user", password.path)
            assertEquals("Bearer recovery-token", password.getHeader("Authorization"))
            assertEquals("""{"password":"new-synthetic"}""", password.body.readUtf8())
            val logout = f.request()
            assertEquals("POST", logout.method)
            assertEquals("/auth/v1/logout?scope=local", logout.path)
            assertEquals("Bearer recovery-token", logout.getHeader("Authorization"))
            assertTrue(recovery.invalidated.value)
            assertTrue(recovery.changePassword("new-synthetic") is DomainResult.Failure)
            assertTrue(f.memory.session === original)
            assertEquals(AccountSession.Active(OWNER), f.account.session.value)
            assertFalse(f.messages.any { "recovery-token" in it || "new-synthetic" in it })
        }
    }

    @Test fun cancelledRecoveryRevokesLateVerificationAndDoesNotInstallCredentials() = runTest {
        Fixture(guest = true).use { f ->
            val email = "other@example.test"
            val recovery = f.recovery.open(email)
            val tokens = f.tokens(ITEM, "late-recovery", "late-refresh").replace(
                """"user":{""", """"user":{"email":"$email",""",
            )
            f.server.enqueue(json(tokens).setBodyDelay(300, java.util.concurrent.TimeUnit.MILLISECONDS))
            f.server.enqueue(MockResponse().setResponseCode(204))
            val verify = async { recovery.verify("012345") }
            assertEquals("/auth/v1/verify", f.request().path)
            recovery.close()
            assertTrue(verify.await() is DomainResult.Failure)
            val logout = f.request()
            assertEquals("/auth/v1/logout?scope=local", logout.path)
            assertEquals("Bearer late-recovery", logout.getHeader("Authorization"))
            assertEquals(AccountSession.Guest, f.account.session.value)
            assertNull(f.memory.session)
            assertNull(f.session.currentAccessToken())
        }
    }

    @Test fun `unified results distinguish place and pin and allow an empty nonterminal page`() = runTest {
        Fixture(guest = true).use { f ->
            val api = f.api(GlobalSearchApi::class.java)
            val input = GlobalSearchRequestDto(
                "city", listOf("PLACE"), listOf(1), listOf(2), false, 5, 0, includePublicMusicPins = true,
            )
            f.server.enqueue(json("""{"items":[],"limit":5,"offset":0,"hasMore":true}"""))
            val empty = f.remote.execute({ api.get().search(input) }) {
                it.toDomain(5, 0, includePublicMusicPins = true)
            } as DomainResult.Success
            assertTrue(empty.value.items.isEmpty())
            assertTrue(empty.value.hasMore)
            val first = f.request()
            assertEquals("/functions/v1/v1-search", first.path)
            assertNull(first.getHeader("Authorization"))
            val body = jsonParser.parseToJsonElement(first.body.readUtf8()).jsonObject
            assertEquals("true", body.getValue("includePublicMusicPins").jsonPrimitive.content)
            assertEquals("1", body.getValue("genreIds").jsonArray.single().jsonPrimitive.content)
            f.server.enqueue(json("""{
                "items":[{"id":"$ITEM","title":"City","category":"PLACE","placeKind":"PLACE"},
                         {"id":"$TRACK","title":"Pin","category":"PLACE","placeKind":"PIN"}],
                "limit":5,"offset":5,"hasMore":false
            }"""))
            val next = f.remote.execute({ api.get().search(input.copy(offset = 5)) }) {
                it.toDomain(5, 5, includePublicMusicPins = true)
            }
            assertEquals(listOf(SearchPlaceKind.PLACE, SearchPlaceKind.PIN),
                (next as DomainResult.Success).value.items.map { it.placeKind })
            f.server.enqueue(json("""{
                "items":[{"id":"$ITEM","title":"City","category":"PLACE"}],"limit":5,"offset":0,"hasMore":false
            }"""))
            val city = f.remote.execute({ api.get().search(input.copy(includePublicMusicPins = false)) }) {
                it.toDomain(5, 0, includePublicMusicPins = false)
            } as DomainResult.Success
            assertEquals(SearchPlaceKind.PLACE, city.value.items.single().placeKind)
        }
    }

    @Test fun `four generation actions verify catalog identities without saving a playlist`() = runTest {
        Fixture().use { f ->
            val repository = RemotePlaylistGeneration(f.api(PlaylistGenerationApi::class.java), f.remote, f.session)
            val options = GenerationOptions(count = 5, onlyInApp = true, genreIds = listOf(1), moodIds = listOf(3))
            val inputs = listOf(
                "QUICK" to GenerationRequest.Quick("quick", options),
                "ADVANCED" to GenerationRequest.Advanced("advanced", options),
                "PLACE" to GenerationRequest.Place(options = options, musicPinId = ITEM),
                "JOURNEY" to GenerationRequest.Journey(
                    listOf(JourneyStop(ITEM, JourneyStopKind.PLACE), JourneyStop(TRACK, JourneyStopKind.PIN)), options,
                ),
            )
            for ((mode, input) in inputs) {
                f.server.enqueue(json("""{
                    "title":"Draft","description":"AI draft","warnings":[],
                    "items":[{"trackId":"$TRACK","position":1,"reason":"Match","availability":"IN_APP"}]
                }"""))
                f.server.enqueue(json("""[{"id":"$TRACK","title":"Track","duration_ms":32000}]"""))
                val generated = repository.generate(input) as DomainResult.Success
                assertEquals(listOf(TRACK), generated.value.items.map { it.trackId })
                val request = f.request()
                assertEquals("/functions/v1/v1-generate-playlist", request.path)
                assertEquals("Bearer access-a", request.getHeader("Authorization"))
                val body = jsonParser.parseToJsonElement(request.body.readUtf8()).jsonObject
                assertEquals(mode, body.getValue("mode").jsonPrimitive.content)
                assertEquals("true", body.getValue("onlyInApp").jsonPrimitive.content)
                if (mode == "PLACE") {
                    assertFalse(body.containsKey("placeId"))
                    assertEquals(ITEM.toString(), body.getValue("musicPinId").jsonPrimitive.content)
                }
                if (mode == "JOURNEY") assertEquals(2, body.getValue("stops").jsonArray.size)
                assertEquals("/rest/v1/tracks", f.request().requestUrl?.encodedPath)
            }
            assertEquals(8, f.server.requestCount)
        }
    }

    @Test fun `nearby sends only the bounded public RPC request and preserves distance order`() = runTest {
        Fixture().use { fixture ->
            val nearby = fixture.mapPlaces()
            val coordinates = (GeoPoint.create(52.52, 13.41) as DomainResult.Success).value
            fixture.server.enqueue(json("""{"items":[
                {"id":"$OTHER","kind":"PIN","title":"Near","latitude":52.521,"longitude":13.411},
                {"id":"$ITEM","kind":"CITY","title":"Far","latitude":52.530,"longitude":13.420}],
                "limit":2,"offset":0,"hasMore":true}"""))
            val result = nearby.getNearby(coordinates, 5_000, PageRequest(2, 0)) as DomainResult.Success
            assertEquals(listOf(OTHER, ITEM), result.value.items.map { it.id })
            assertEquals(listOf(MapPlaceKind.PIN, MapPlaceKind.CITY), result.value.items.map { it.kind })
            assertTrue(result.value.hasMore)
            val request = fixture.request()
            assertEquals("/rest/v1/rpc/get_nearby_places", request.path)
            assertEquals("POST", request.method)
            assertNull(request.getHeader("Authorization"))
            val expected = """{"latitude":52.52,"longitude":13.41,"radiusM":5000,"limit":2,"offset":0}"""
            val actual = jsonParser.parseToJsonElement(request.body.readUtf8())
            assertEquals(jsonParser.parseToJsonElement(expected), actual)
        }
    }

    @Test fun `place cards use the exact published city and official playlist`() = runTest {
        Fixture(guest = true).use { fixture ->
            fixture.server.enqueue(json("""{"type":"FeatureCollection","features":[{
                "geometry":{"type":"Point","coordinates":[13.41,52.52]},
                "properties":{"id":"$ITEM","title":"Fixture city"}}]}"""))
            fixture.server.enqueue(json("""[{"id":"$KEY","cover_path":null}]"""))
            val result = fixture.mapPlaces().getPlace(ITEM) as DomainResult.Success
            assertEquals(ITEM, result.value.id)
            assertEquals(KEY, result.value.playlistId)
            val city = fixture.request().requestUrl
            assertEquals("eq.$ITEM", city?.queryParameter("id"))
            assertEquals("eq.true", city?.queryParameter("is_published"))
            val playlist = fixture.request().requestUrl
            assertEquals("eq.$ITEM", playlist?.queryParameter("place_id"))
            assertEquals("eq.PUBLIC", playlist?.queryParameter("visibility"))
            assertEquals("not.is.null", playlist?.queryParameter("published_at"))
        }
    }

    @Test fun `hidden pin links are discarded before querying the catalog`() = runTest {
        Fixture().use { fixture ->
            for (visibility in listOf("PRIVATE", "UNLISTED")) {
                fixture.server.enqueue(json(pin(visibility)))
                val result = fixture.mapPlaces().getDiscoveryTracks(ITEM, MapPlaceKind.PIN) as DomainResult.Success
                assertTrue(result.value.isEmpty())
                assertEquals("/rest/v1/rpc/get_music_pin", fixture.request().path)
            }
            assertEquals(2, fixture.server.requestCount)
        }
    }

    @Test fun `public pin resolves only its linked recording and accepts the exact external source`() = runTest {
        Fixture(guest = true).use { fixture ->
            fixture.server.enqueue(json(pin("PUBLIC")))
            fixture.server.enqueue(json("""[{"id":"$TRACK","title":"Fixture track","duration_ms":30000}]"""))
            fixture.server.enqueue(json("""{"trackId":"$TRACK","availability":"EXTERNAL_ONLY","provider":"FIXTURE",
                "cacheAllowed":false,"downloadAllowed":false,"externalUrl":"https://recording.invalid/exact"}"""))
            val result = fixture.mapPlaces().getDiscoveryTracks(ITEM, MapPlaceKind.PIN) as DomainResult.Success
            assertEquals(TRACK, result.value.single().id)
            assertEquals(TrackAvailability.EXTERNAL_ONLY, result.value.single().availability)
            assertEquals("/rest/v1/rpc/get_music_pin", fixture.request().path)
            assertEquals("in.($TRACK)", fixture.request().requestUrl?.queryParameter("id"))
            val resolver = fixture.request()
            assertEquals("/functions/v1/v1-resolve-track", resolver.path)
            assertEquals("""{"trackId":"$TRACK"}""", resolver.body.readUtf8())
            assertEquals(3, fixture.server.requestCount)
        }
    }

    @Test fun `measures legacy and batch request counts for a 100 track pin`() = runTest {
        val ids = List(100) { UUID(0, it + 1L) }
        fun rows(requested: List<UUID>) = requested.asReversed().joinToString(",", "[", "]") { id ->
            """{"id":"$id","title":"Track $id","duration_ms":30000}"""
        }
        Fixture(guest = true).use { fixture ->
            val paths = CopyOnWriteArrayList<String>()
            fixture.server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val url = requireNotNull(request.requestUrl)
                    paths += url.encodedPath
                    return when (url.encodedPath) {
                        "/rest/v1/rpc/get_music_pin" -> json(pin("PUBLIC", ids))
                        "/rest/v1/tracks" -> json(rows(requireNotNull(url.queryParameter("id"))
                            .removePrefix("in.(").removeSuffix(")").split(",").map(UUID::fromString)))
                        "/functions/v1/v1-resolve-track" -> {
                            val track = jsonParser.parseToJsonElement(request.body.readUtf8())
                                .jsonObject.getValue("trackId").jsonPrimitive.content
                            json("""{"trackId":"$track","availability":"EXTERNAL_ONLY","provider":"FIXTURE",
                                "cacheAllowed":false,"downloadAllowed":false,
                                "externalUrl":"https://recording.invalid/exact"}""")
                        }
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
            val legacyOwn = fixture.trackCatalog().getTrack(ids.first())
            assertTrue(legacyOwn is DomainResult.Success)
            assertEquals(listOf("/rest/v1/tracks", "/functions/v1/v1-resolve-track"), paths.toList())
            paths.clear()

            val legacyPublic = fixture.mapPlaces()
            repeat(2) {
                val old = legacyPublic.getDiscoveryTracks(ITEM, MapPlaceKind.PIN) as DomainResult.Success
                assertEquals(ids.take(12), old.value.map { it.id })
            }
            assertEquals(24, paths.count { it == "/rest/v1/tracks" })
            assertEquals(24, paths.count { it == "/functions/v1/v1-resolve-track" })
            paths.clear()

            val pin = fixture.pins().get(ITEM) as DomainResult.Success
            val records = fixture.metadata().read(pin.value.trackIds) as DomainResult.Success
            assertEquals(ids.asReversed(), records.value.map { it.id })
            assertEquals(listOf("/rest/v1/rpc/get_music_pin", "/rest/v1/tracks"), paths.toList())
        }
    }

    @Test fun `catalog rows survive unavailable sources at every position and a playback rate limit`() = runTest {
        Fixture(guest = true).use { fixture ->
            val ids = listOf(TRACK, OTHER, KEY)
            fixture.server.enqueue(json(ids.joinToString(",", "[", "]") {
                """{"id":"$it","title":"Track $it","duration_ms":30000}"""
            }))
            val records = (fixture.metadata().read(ids) as DomainResult.Success).value
            assertEquals(1, fixture.server.requestCount)
            for (id in ids) {
                fixture.server.enqueue(json("""{"code":"TRACK_UNAVAILABLE"}""", 404))
                assertEquals(DomainResult.Failure(DomainError.SourceUnavailable()), fixture.sources().resolve(id))
            }
            fixture.server.enqueue(json("""{"code":"RATE_LIMITED"}""", 429))
            assertEquals(DomainResult.Failure(DomainError.RateLimited()), fixture.sources().resolve(OTHER))
            assertEquals(ids, records.map { it.id })
            assertEquals(5, fixture.server.requestCount)
        }
    }

    private class Fixture(expired: Boolean = false, guest: Boolean = false) : AutoCloseable {
        val server = MockWebServer()
        val messages = CopyOnWriteArrayList<String>()
        val memory = MemoryStore(if (guest) null else StoredSession(
            OWNER, "access-a", "refresh-a", Instant.now().epochSecond + if (expired) -60L else 3600L,
        ))
        private val config = NetworkConfig("https://localhost:${server.port}/", "sb_publishable_fixture")
        private val state = SessionState(memory)
        private val log = com.soundscape.app.core.network.SafeNetworkLoggingInterceptor { messages += it }
        private val client = OkHttpClient.Builder().retryOnConnectionFailure(false)
            .addInterceptor(ApiCredentialsInterceptor(config) { error("Ambient credentials must not be read") })
            .addInterceptor(log)
            .addInterceptor { chain ->
                val request = chain.request()
                chain.proceed(request.newBuilder().url(request.url.newBuilder().scheme("http").build()).build())
            }.build()
        private val retrofit = Retrofit.Builder().baseUrl(config.url).client(client)
            .addConverterFactory(jsonParser.asConverterFactory("application/json".toMediaType())).build()
        val remote = RemoteCall(config, ConnectivityChecker { false }, NetworkErrorMapper(jsonParser))
        private val authApi = api(SessionApi::class.java)
        private val authorization = SessionAuthorization(authApi, remote, state)
        val session = SupabaseProfileSession(authApi, api(ProfileApi::class.java), remote, state, authorization)
        val account = RemoteAccountRepository(authApi, remote, session, jsonParser, authorization)
        val recovery = SupabasePasswordRecovery(authApi, remote, state)
        val diary = RemoteMusicDiary(api(DiaryApi::class.java), session, remote)
        val shares = RemoteShares(api(ShareApi::class.java), session, remote)

        fun mapPlaces() = RemoteMusicPlaces(
            api(MapContentApi::class.java), remote, RemoteVisiblePlacesReader(api(PlacesApi::class.java), remote),
            RemotePlaylistReader(api(PlaylistsApi::class.java), remote, session),
            pins(), trackCatalog(),
        )

        fun pins() = RemoteMusicPins(api(PinApi::class.java), session, remote)
        fun metadata() = RemotePlaylistGeneration(api(PlaylistGenerationApi::class.java), remote, session)
        fun sources() = RemotePlaybackSourceResolver(api(ResolveTrackApi::class.java), remote, session)
        fun trackCatalog() = RemoteTrackCatalog(RemoteTrackSearcher(api(TracksApi::class.java), remote),
            metadata(), sources())

        fun <T : Any> api(type: Class<T>): Lazy<T> = Lazy { retrofit.create(type) }

        suspend fun request() = withContext(Dispatchers.IO) { requireNotNull(server.takeRequest(5, SECONDS)) }

        fun tokens(id: UUID, access: String, refresh: String) =
            """{"access_token":"$access","refresh_token":"$refresh","expires_in":3600,"user":{"id":"$id"}}"""

        fun profile(id: UUID) = """{"id":"$id","username":"Second","role":"USER","avatarPath":null}"""

        fun diary(revision: Long = 2) = """{
            "id":"$ITEM","ownerId":"$OWNER","title":"Diary","eventDate":"2026-11-28","locationName":"City",
            "visibility":"PUBLIC","trackIds":["$TRACK"],"photoPaths":[],"revision":$revision
        }"""

        override fun close() = server.close()
    }

    private class MemoryStore(@Volatile var session: StoredSession?) : SessionStorage {
        override fun read() = session
        override fun write(session: StoredSession?) { this.session = session }
    }

    private companion object {
        val jsonParser = Json { ignoreUnknownKeys = true }
        val OWNER = UUID.fromString("11111111-1111-4111-8111-111111111111")
        val ITEM = UUID.fromString("22222222-2222-4222-8222-222222222222")
        val TRACK = UUID.fromString("33333333-3333-4333-8333-333333333333")
        val KEY = UUID.fromString("44444444-4444-4444-8444-444444444444")
        val OTHER = UUID.fromString("55555555-5555-4555-8555-555555555555")
        val INPUT = DiaryInput("Diary", LocalDate.of(2026, 11, 28), listOf(TRACK), locationName = "City")
        val MUTATION = MutationIdentity(OWNER, ITEM, KEY, 2)
        const val SAVE_DIARY = "/rest/v1/rpc/save_travel_event"
        const val REFRESH_ROUTE = "/auth/v1/token?grant_type=refresh_token"

        fun pin(visibility: String, ids: List<UUID> = listOf(TRACK)) = """{"id":"$ITEM","ownerId":"$OWNER",
            "title":"Fixture pin","latitude":52.52,"longitude":13.41,"visibility":"$visibility",
            "trackIds":${ids.joinToString(",", "[", "]") { "\"$it\"" }},
            "photoPaths":[],"revision":1}"""

        fun json(body: String, status: Int = 200) = MockResponse().setResponseCode(status)
            .setHeader("Content-Type", "application/json").setBody(body)
    }
}
